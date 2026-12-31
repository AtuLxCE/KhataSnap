package np.paisaledger;

import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class AppearanceTest {
    @Test public void systemFollowsDeviceNightMode() {
        assertEquals(Appearance.LIGHT, Appearance.SYSTEM.resolve(false));
        assertEquals(Appearance.DARK, Appearance.SYSTEM.resolve(true));
    }

    @Test public void explicitChoicesIgnoreDeviceNightMode() {
        assertEquals(Appearance.LIGHT, Appearance.LIGHT.resolve(true));
        assertEquals(Appearance.DARK, Appearance.DARK.resolve(false));
    }

    @Test public void darkUsesTrueBlackAmoledPalette() {
        assertEquals(0xff000000, Appearance.DARK.palette.page());
        assertTrue(Appearance.DARK.palette.isDark());
        assertFalse(Appearance.LIGHT.palette.isDark());
    }

    @Test public void oldPreferencesMigrateAndUnknownDefaultsToSystem() {
        assertEquals(Appearance.DARK, Appearance.from("AMOLED"));
        assertEquals(Appearance.DARK, Appearance.from("DARK"));
        assertEquals(Appearance.LIGHT, Appearance.from("LIGHT"));
        assertEquals(Appearance.SYSTEM, Appearance.from(null));
        assertEquals(Appearance.SYSTEM, Appearance.from("unknown"));
    }
}
