package io.github.anugrah55.muk

import org.junit.Assert.*
import org.junit.Test

class DevicePageTest {
    @Test fun verifyBothPageAndAppForSamsungSettingsForwarding() {
        val app = "com.samsung.android.lool"
        val title = Element(1,"TextView","Power saving","",Box(0,0,30,20),owner=app)
        val detail = title.copy(id=2,label="Remaining time",viewId="$app:id/power_saving_mode_description")
        val page = Screen(app,"",listOf(title,detail),300,700)
        assertTrue(Shortcuts.samsungBattery(page))
        assertFalse(Shortcuts.samsungBattery(page.copy(app="other")))
        assertFalse(Shortcuts.samsungBattery(page.copy(elements=listOf(title))))
        assertFalse(Shortcuts.samsungBattery(page.copy(elements=listOf(title.copy(label="Battery activity"),detail))))
    }
}
