#!/usr/bin/env python3
"""Drafts the "What's new" for a production release, and posts it to an issue for the maintainer.

Play's internal track gets notes for one build at a time. Production users skip most builds, so
theirs cover every commit since the last production version: what changed for them, most important
first, in at most five bullets and 500 characters.

This is a trial: it never contacts Google Play and releases nothing. A GitHub release that isn't
marked as a prerelease stands for a production version. Until there is one, a draft covers the two
weeks before the newest build.

    production_notes.py print [--since 2000] [--head 2056]   Print a draft.
    production_notes.py post  [--since 2000] [--now]         Comment it on the issue, once per
                                                             version, after a day with no newer build.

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
    production: bool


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


def base_build(builds: list, head: Build) -> Optional[Build]:
    """The version production users would be coming from, or a stand-in until there is one."""
    earlier = [build for build in builds if build.version < head.version]
    production = [build for build in earlier if build.production]
    if production:
        return max(production)
    stand_in = [build for build in earlier if head.published - build.published >= TRIAL_RANGE]
    return max(stand_in, default=None)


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
        ".[] | select(.draft | not) | {tag_name, published_at, prerelease} | @json",
    )
    return [
        Build(
            int(release["tag_name"][1:]),
            datetime.fromisoformat(release["published_at"].replace("Z", "+00:00")),
            not release["prerelease"],
        )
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


def marker(version: int) -> str:
    return f"<!-- production-notes v{version} -->"


def comment_for(draft: Draft, base: Build, head: Build) -> str:
    source = (
        f"since production version {base.version}"
        if base.production
        else f"since version {base.version}, standing in for a production version"
    )
    parts = [
        marker(head.version),
        f"**Version {head.version}**, {source}. {len(draft.text)} of {MAX_CHARACTERS} characters.",
        "",
        code_block(draft.text),
    ]
    if draft.left_out:
        parts += ["", "Left out:", "", code_block("\n".join(draft.left_out))]
    return "\n".join(parts)


def post(repository: str, version: int, body: str) -> None:
    """Comment `body` on the trial's issue, unless that version already has a draft there."""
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
            ".[] | {body, login: .user.login} | @json",
        )
        if any(c["login"] == BOT and c["body"].startswith(marker(version)) for c in comments):
            print(f"Version {version} already has a draft on issue #{number}")
            return
    run("gh", "api", f"repos/{repository}/issues/{number}/comments", "--input", "-", stdin=json.dumps({"body": body}))
    print(f"Posted the draft for version {version} on issue #{number}")


def main(arguments: list, now: datetime) -> None:
    parser = argparse.ArgumentParser(description="Draft the release notes for production.")
    parser.add_argument("command", choices=["print", "post"])
    parser.add_argument("--since", type=int, help="version to start after, instead of the last production one")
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
    if head.production:
        print(f"Version {head.version} is already in production")
        return
    base = find_build(builds, options.since) if options.since else base_build(builds, head)
    if base is None:
        print(f"No production version, and none two weeks older than {head.version}, to start from")
        return

    draft = draft_notes(read_commits(base.version, head.version))
    if not draft.bullets:
        print(f"Nothing users would notice between versions {base.version} and {head.version}")
        return
    body = comment_for(draft, base, head)
    print(body)
    if options.command == "post":
        post(repository, head.version, body)


if __name__ == "__main__":
    main(sys.argv[1:], datetime.now(timezone.utc))
