#!/usr/bin/env python3
"""Drafts the "What's new" for a production release, and posts it to an issue for the maintainer.

Play's internal track gets notes for one build at a time. Production users skip most builds, so
theirs cover every commit since the last production version: what changed for them, most important
first, in at most five bullets and 500 characters.

This is a trial: it releases nothing. play_production_version.py finds the production version, for
--production. Without one, a draft covers the two weeks before the newest build.

    production_notes.py print [--production 2015] [--head 2056]
        Print a draft.
    production_notes.py post [--production 2015] [--now]
        Comment it on the issue, once per version, after a day with no newer build.

Needs `gh` signed in, GITHUB_REPOSITORY, and a complete clone with tags. Standard library only.
"""

import argparse
import json
import os
import re
import subprocess
import sys
from datetime import datetime, timedelta, timezone
from typing import NamedTuple, Optional

MAX_BULLETS = 5
MAX_CHARACTERS = 500  # Play's limit for each language.
QUIET = timedelta(hours=24)
TRIAL_RANGE = timedelta(days=14)
ISSUE_TITLE = "Draft release notes for production (trial)"
BOT = "github-actions[bot]"

LIBRARIES = "Update the libraries the app uses"
UNNOTICED = re.compile(r"^(ci|docs|internal|tests?|todo|build|refactor)(\([^)]*\))?:", re.IGNORECASE)
DEPENDENCIES = re.compile(r"^(update dependencies|bump )", re.IGNORECASE)
# A status the dependency batch used to add to its title, e.g. "— CHECKS FAILING".
STATUS = re.compile(r"\s+[—–-]+\s+[A-Z][A-Z ]{5,}$")
FIX = re.compile(r"^(fix|stop|prevent|restore)\b", re.IGNORECASE)
REVERT = re.compile(r'^Revert "(.*)"$')


class Commit(NamedTuple):
    subject: str
    paths: list


class Build(NamedTuple):
    version: int
    published: datetime


class Draft(NamedTuple):
    bullets: list
    left_out: list  # Worth telling users, but didn't fit.

    @property
    def text(self) -> str:
        return format_notes(self.bullets)


def format_notes(bullets: list) -> str:
    return "\n".join(f"• {bullet}" for bullet in bullets)


def reaches_the_app(path: str) -> bool:
    """False for documentation, the repository's own dotfiles and the separately deployed backend.

    The same paths as `is_noise` in ci.yml, which writes the internal track's notes.
    """
    return not (path.startswith(("docs/", ".", "functions/")) or path.endswith(".md"))


def without_reverts(commits: list) -> list:
    """`commits`, oldest first, less each change that a later one undid, and the revert itself."""
    kept = []
    for commit in commits:
        undone = REVERT.match(commit.subject)
        if undone:
            match = next((c for c in reversed(kept) if c.subject == undone.group(1)), None)
            if match is not None:
                kept.remove(match)
                continue
        kept.append(commit)
    return kept


def draft_notes(commits: list) -> Draft:
    """The notes for `commits`, oldest first: fixes before the rest, and the newest first in each."""
    subjects = []
    libraries = False
    for commit in without_reverts(commits):
        subject = STATUS.sub("", commit.subject).strip()
        if UNNOTICED.match(subject) or not any(map(reaches_the_app, commit.paths)):
            continue
        if DEPENDENCIES.match(subject):
            libraries = True
        elif subject not in subjects:
            subjects.append(subject)
    if not subjects:
        return Draft([LIBRARIES] if libraries else [], [])

    subjects.reverse()
    subjects.sort(key=lambda subject: FIX.match(subject) is None)  # Stable, so newest stays first.
    bullets, left_out = [], []
    for subject in subjects:
        fits = len(format_notes([*bullets, subject])) <= MAX_CHARACTERS
        (bullets if fits and len(bullets) < MAX_BULLETS else left_out).append(subject)
    return Draft(bullets, left_out)


def stand_in_build(builds: list, head: Build) -> Optional[Build]:
    """The build to start from while nothing is in production."""
    return max((build for build in builds if head.published - build.published >= TRIAL_RANGE), default=None)


def run(*command: str, stdin: Optional[str] = None) -> str:
    result = subprocess.run(command, input=stdin, capture_output=True, text=True)
    if result.returncode != 0:
        sys.exit(f"{' '.join(command[:3])} failed ({result.returncode}): {result.stderr.strip()}")
    return result.stdout


def api_lines(path: str, jq: str) -> list:
    """Every page of a GitHub list, as the JSON objects `jq` makes of its items."""
    return [json.loads(line) for line in run("gh", "api", "--paginate", path, "--jq", jq).splitlines()]


def read_builds(repository: str) -> list:
    """Every published build. Each has a GitHub release tagged v<versionCode>."""
    releases = api_lines(
        f"repos/{repository}/releases?per_page=100",
        ".[] | select(.draft | not) | {tag_name, published_at} | @json",
    )
    return [
        Build(int(release["tag_name"][1:]), datetime.fromisoformat(release["published_at"].replace("Z", "+00:00")))
        for release in releases
        if re.fullmatch(r"v[0-9]+", release["tag_name"])
    ]


def read_commits(base: int, head: int) -> list:
    """The commits after version `base` up to version `head`, oldest first."""
    log = run(
        "git", "log", "--reverse", "--no-renames", "--name-only", "-z", "--format=%x01%s%x02",
        f"refs/tags/v{base}..refs/tags/v{head}",
    )
    commits = []
    for entry in log.split("\x01")[1:]:
        subject, _, paths = entry.partition("\x02")
        commits.append(Commit(subject, [path.strip("\n") for path in paths.split("\0") if path.strip("\n")]))
    return commits


def find_build(builds: list, version: int) -> Build:
    for build in builds:
        if build.version == version:
            return build
    sys.exit(f"No published build has version {version}")


def code_block(text: str) -> str:
    """`text` shown as written: names in commit titles must not notify anyone or format the comment."""
    fence = "`" * max(3, *(len(ticks) + 1 for ticks in re.findall("`+", text)), 0)
    return f"{fence}text\n{text}\n{fence}"


def marker(head: Build, base: Build) -> str:
    """Starts a draft's comment. A later run finds it by version, and redoes it if the start moved."""
    return f"{version_marker(head)} since v{base.version} -->"


def version_marker(head: Build) -> str:
    return f"<!-- production-notes v{head.version}"


def comment_for(draft: Draft, base: Build, head: Build, in_production: bool) -> str:
    source = (
        f"since production version {base.version}"
        if in_production
        else f"since version {base.version}, standing in for a production version"
    )
    parts = [
        marker(head, base),
        f"**Version {head.version}**, {source}. {len(draft.text)} of {MAX_CHARACTERS} characters.",
        "",
        code_block(draft.text),
    ]
    if draft.left_out:
        parts += ["", "Left out:", "", code_block("\n".join(draft.left_out))]
    return "\n".join(parts)


def post(repository: str, head: Build, base: Build, body: str) -> None:
    """Comment `body` on the trial's issue, or correct that version's draft if it started elsewhere."""
    issues = api_lines(
        f"repos/{repository}/issues?state=open&per_page=100&creator={BOT.replace('[', '%5B').replace(']', '%5D')}",
        ".[] | {number, title, login: .user.login} | @json",
    )
    # Anyone can open an issue with this title, so the author has to match too.
    number = next((i["number"] for i in issues if i["title"] == ISSUE_TITLE and i["login"] == BOT), None)
    if number is None:
        issue = {
            "title": ISSUE_TITLE,
            "body": "Each comment is a draft of Google Play's \"What's new\" for a production release, "
            "written once a build has gone 24 hours without a newer one. Nothing is released.",
            "assignees": [repository.split("/")[0]],
        }
        created = run(
            "gh", "api", f"repos/{repository}/issues", "--input", "-", "--jq", ".number", stdin=json.dumps(issue)
        )
        number = int(created)
        print(f"Opened issue #{number}")
    else:
        comments = api_lines(
            f"repos/{repository}/issues/{number}/comments?per_page=100",
            ".[] | {id, body, login: .user.login} | @json",
        )
        # The space keeps version 20 from matching 205.
        drafts = [c for c in comments if c["login"] == BOT and c["body"].startswith(version_marker(head) + " ")]
        if any(c["body"].startswith(marker(head, base)) for c in drafts):
            print(f"Version {head.version} already has a draft on issue #{number}")
            return
        if drafts:
            path = f"repos/{repository}/issues/comments/{drafts[0]['id']}"
            run("gh", "api", "-X", "PATCH", path, "--input", "-", stdin=json.dumps({"body": body}))
            print(f"Corrected the draft for version {head.version} on issue #{number}")
            return
    run("gh", "api", f"repos/{repository}/issues/{number}/comments", "--input", "-", stdin=json.dumps({"body": body}))
    print(f"Posted the draft for version {head.version} on issue #{number}")


def main(arguments: list, now: datetime) -> None:
    parser = argparse.ArgumentParser(description="Draft the release notes for production.")
    parser.add_argument("command", choices=["print", "post"])
    parser.add_argument("--production", type=int, help="version in production, which the draft starts after")
    parser.add_argument("--head", type=int, help="version to describe, instead of the newest")
    parser.add_argument("--now", action="store_true", help="don't wait for a day with no newer build")
    options = parser.parse_args(arguments)
    repository = os.environ["GITHUB_REPOSITORY"]

    builds = read_builds(repository)
    if not builds:
        print("No build has been published yet")
        return
    head = find_build(builds, options.head) if options.head else max(builds)
    if options.command == "post" and not options.now and now - head.published < QUIET:
        print(f"Version {head.version} was published at {head.published:%Y-%m-%d %H:%M} UTC; waiting for 24 quiet hours")
        return
    if options.production and options.production >= head.version:
        print(f"Production is already on version {options.production}")
        return
    base = find_build(builds, options.production) if options.production else stand_in_build(builds, head)
    if base is None:
        print(f"No production version, and none two weeks older than {head.version}, to start from")
        return

    draft = draft_notes(read_commits(base.version, head.version))
    if not draft.bullets:
        print(f"Nothing users would notice between versions {base.version} and {head.version}")
        return
    body = comment_for(draft, base, head, in_production=bool(options.production))
    print(body)
    if options.command == "post":
        post(repository, head, base, body)


if __name__ == "__main__":
    main(sys.argv[1:], datetime.now(timezone.utc))
