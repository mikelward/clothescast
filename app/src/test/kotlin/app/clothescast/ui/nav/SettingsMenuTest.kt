package app.clothescast.ui.nav

import app.clothescast.ui.settings.SettingsDest
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/** The Settings root menu's rows. */
class SettingsMenuTest {
    @Test
    fun `Account sits just above Privacy where Google sign-in is offered`() {
        val rows = settingsMenuDests(accountAvailable = true)
        rows shouldContain SettingsDest.ACCOUNT
        rows.indexOf(SettingsDest.PRIVACY) - rows.indexOf(SettingsDest.ACCOUNT) shouldBe 1
    }

    @Test
    fun `a build without Google sign-in has no Account row, and every other row`() {
        val rows = settingsMenuDests(accountAvailable = false)
        rows shouldNotContain SettingsDest.ACCOUNT
        rows shouldBe SettingsDest.entries - SettingsDest.ACCOUNT
    }
}
