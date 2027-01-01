package com.eveningoutpost.dexdrip.services;

import static com.google.common.truth.Truth.assertWithMessage;

import android.app.Notification;
import android.app.NotificationManager;
import android.content.ComponentName;
import android.content.pm.PackageManager;
import android.provider.Settings;

import com.eveningoutpost.dexdrip.BestGlucose;
import com.eveningoutpost.dexdrip.RobolectricTestWithConfig;
import com.eveningoutpost.dexdrip.xdrip;
import com.eveningoutpost.dexdrip.models.BgReading;
import com.eveningoutpost.dexdrip.models.JoH;
import com.eveningoutpost.dexdrip.utilitymodels.Constants;
import com.eveningoutpost.dexdrip.utilitymodels.Inevitable;
import com.eveningoutpost.dexdrip.utilitymodels.PersistentStore;
import com.eveningoutpost.dexdrip.utils.DexCollectionType;

import org.junit.Before;
import org.junit.Test;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.shadows.ShadowNotificationManager;

import lombok.val;

public class UiBasedCollectorTest extends RobolectricTestWithConfig {

    @Before
    @Override
    public void setUp() {
        super.setUp();
        PersistentStore.setLong("UI_BASED_STORE_LAST_VALUE", 0);
        PersistentStore.setLong("UI_BASED_STORE_LAST_REPEAT", 0);
        PersistentStore.setLong("UI_BASED_STORE_LAST_TIME", 0);
        val ui = new UiBasedCollector();
        ui.onListenerConnected(); // resets the reconnect attempts
        ui.onListenerDisconnected();
        JoH.clearRatelimit("companion-reconnect");
    }

    @Test
    public void isValidMmolTest() {

        assertWithMessage("good 1").that(UiBasedCollector.isValidMmol("5.6")).isTrue();
        assertWithMessage("good 2").that(UiBasedCollector.isValidMmol("5.55")).isTrue();
        assertWithMessage("good 3").that(UiBasedCollector.isValidMmol("12.34")).isTrue();

        assertWithMessage("bad 1").that(UiBasedCollector.isValidMmol("555")).isFalse();
        assertWithMessage("bad 2").that(UiBasedCollector.isValidMmol("abc")).isFalse();
        assertWithMessage("bad 3").that(UiBasedCollector.isValidMmol("abc 12.34")).isFalse();
        assertWithMessage("bad 4").that(UiBasedCollector.isValidMmol("abc12.34")).isFalse();
        assertWithMessage("bad 5").that(UiBasedCollector.isValidMmol("12.34abc")).isFalse();
        assertWithMessage("bad 6").that(UiBasedCollector.isValidMmol("5..55")).isFalse();
        assertWithMessage("bad 7").that(UiBasedCollector.isValidMmol("5.")).isFalse();
        assertWithMessage("bad 8").that(UiBasedCollector.isValidMmol(".5")).isFalse();
        assertWithMessage("bad 9").that(UiBasedCollector.isValidMmol("5")).isFalse();


    }

    @Test
    public void filterStringTest() {
        val i = new UiBasedCollector();
        val spec1 = "non spec";
        val spec2 = "≤5.123";
        val spec2p = "5.123";
        val spec3 = "≥100.123";
        val spec3p = "100.123";
        val spec4 = "\u0038\u002c\u0039\u00a0\u006d\u006d\u006f\u006c\u2060\u002f\u2060\u006c\u0020";
        val spec4p = "8,9";
        val spec5 = "\u0038\u002c\u0039\u00a0\u006d\u006d\u006f\u006c\u2060\u002f\u2060\u2191\u2b06\u006c\u0020";
        val spec5p = "8,9";
        assertWithMessage("null test pass through 1").that(i.filterString(spec1)).isEqualTo(spec1);
        assertWithMessage("null test pass through 2").that(i.filterString(spec2)).isEqualTo(spec2);
        assertWithMessage("null test pass through 3").that(i.filterString(spec3)).isEqualTo(spec3);
        i.lastPackage = "hello world";
        assertWithMessage("non 1").that(i.filterString(spec1)).isEqualTo(spec1);
        assertWithMessage("gte 1").that(i.filterString(spec2)).isEqualTo(spec2p);
        assertWithMessage("lte 1").that(i.filterString(spec3)).isEqualTo(spec3p);
        assertWithMessage("gc1 1").that(i.filterString(spec4)).isEqualTo(spec4p);
        assertWithMessage("gc1 2").that(i.filterString(spec5)).isEqualTo(spec5p);
    }

    @Test
    public void parseIoBOmnipodTest() {
        val i = new UiBasedCollector();

        val valid = "Automated Mode (IOB: 5.1 U)";
        val invalid = "Foobar";

        assertWithMessage("valid Omnipod IoB message").that(i.parseIoB(valid)).isEqualTo(5.1);
        assertWithMessage("invalid IoB message").that(i.parseIoB(invalid)).isNull();
    }

    @Test
    public void parseIoBMiniMedTest() {
        val i = new UiBasedCollector();

        val valid = "2.400 U";
        val invalidNoUnit = "2.400";
        val invalidExtraText = "Active Insulin 2.400 U";

        assertWithMessage("valid MiniMed IoB message").that(i.parseIoB(valid)).isEqualTo(2.4);
        assertWithMessage("invalid IoB message (no unit)").that(i.parseIoB(invalidNoUnit)).isNull();
        assertWithMessage("invalid IoB message (extra text)").that(i.parseIoB(invalidExtraText)).isNull();
    }

    // standard 5 minute apart readings are all accepted
    @Test
    public void deDupeTest1() {
        BgReading.deleteALL();
        val ui = new UiBasedCollector();
        val start = JoH.tsl();
        for (int i = 0; i < 50; i++) {
            val ts = start + (Constants.SECOND_IN_MS * 300 * i);
            val mgdl = i + 100;
            val result = ui.handleNewValue(ts, mgdl);
            assertWithMessage("deDupeTest1 ts: " + ts + " mgdl: " + mgdl).that(result).isTrue();
        }
    }

    // differing 1 minute apart readings are all accepted
    @Test
    public void deDupeTest2() {
        BgReading.deleteALL();
        val ui = new UiBasedCollector();
        val start = JoH.tsl();
        for (int i = 0; i < 50; i++) {
            val ts = start + (Constants.SECOND_IN_MS * 60 * i);
            val mgdl = i + 100;
            val result = ui.handleNewValue(ts, mgdl);
            assertWithMessage("deDupeTest2 ts: " + ts + " mgdl: " + mgdl).that(result).isTrue();
        }
    }

    // differing readings 5 seconds apart are rejected
    @Test
    public void deDupeTest3() {
        BgReading.deleteALL();
        val ui = new UiBasedCollector();
        val start = JoH.tsl();
        assertWithMessage("deDupeTest3 A ts: ")
                .that(ui.handleNewValue(start + (Constants.SECOND_IN_MS * 5 * 0), 100)).isTrue();
        assertWithMessage("deDupeTest3 B ts: ")
                .that(ui.handleNewValue(start + (Constants.SECOND_IN_MS * 5 * 1), 101)).isFalse();
    }

    // differing readings 15 seconds apart are accepted
    @Test
    public void deDupeTest4() {
        BgReading.deleteALL();
        val ui = new UiBasedCollector();
        val start = JoH.tsl();
        assertWithMessage("deDupeTest4 A ts: ")
                .that(ui.handleNewValue(start + (Constants.SECOND_IN_MS * 15 * 0), 100)).isTrue();
        assertWithMessage("deDupeTest4 B ts: ")
                .that(ui.handleNewValue(start + (Constants.SECOND_IN_MS * 15 * 1), 101)).isTrue();
    }

    // same readings 2 minutes apart are rejected
    @Test
    public void deDupeTest5() {
        BgReading.deleteALL();
        val ui = new UiBasedCollector();
        val start = JoH.tsl();
        assertWithMessage("deDupeTest5 A ts: ")
                .that(ui.handleNewValue(start + (Constants.MINUTE_IN_MS * 2 * 0), 100)).isTrue();
        assertWithMessage("deDupeTest5 B ts: ")
                .that(ui.handleNewValue(start + (Constants.MINUTE_IN_MS * 2 * 1), 100)).isFalse();
    }

    // same readings 4 minutes apart are rejected
    @Test
    public void deDupeTest6() {
        BgReading.deleteALL();
        val ui = new UiBasedCollector();
        val start = JoH.tsl();
        assertWithMessage("deDupeTest5 A ts: ")
                .that(ui.handleNewValue(start + (Constants.MINUTE_IN_MS * 4 * 0), 100)).isTrue();
        assertWithMessage("deDupeTest5 B ts: ")
                .that(ui.handleNewValue(start + (Constants.MINUTE_IN_MS * 4 * 1), 100)).isFalse();
    }


    // same readings 5 minutes apart are allowed
    @Test
    public void deDupeTest7() {
        BgReading.deleteALL();
        val ui = new UiBasedCollector();
        val start = JoH.tsl();
        assertWithMessage("deDupeTest5 A ts: ")
                .that(ui.handleNewValue(start + (Constants.MINUTE_IN_MS * 5 * 0), 100)).isTrue();
        assertWithMessage("deDupeTest5 B ts: ")
                .that(ui.handleNewValue(start + (Constants.MINUTE_IN_MS * 5 * 1), 100)).isTrue();
    }

    /**
     * Characterization: different values 5 minutes apart should always be accepted.
     * Exercises the normal case where the sensor provides fresh, unique readings
     * every 5 minutes.
     */
    @Test
    public void deDupeTest_differentValues5minApart_accepted() {
        // :: Setup
        BgReading.deleteALL();
        val ui = new UiBasedCollector();
        val start = JoH.tsl();

        // :: Act & Verify
        assertWithMessage("first reading accepted")
                .that(ui.handleNewValue(start, 100)).isTrue();
        assertWithMessage("different value 5 min later accepted")
                .that(ui.handleNewValue(start + Constants.MINUTE_IN_MS * 5, 110)).isTrue();
        assertWithMessage("different value 10 min later accepted")
                .that(ui.handleNewValue(start + Constants.MINUTE_IN_MS * 10, 120)).isTrue();
    }

    /**
     * Characterization: same value 10 minutes apart should be accepted.
     * When the sensor genuinely reads the same value after a full update cycle,
     * it should be recorded.
     */
    @Test
    public void deDupeTest_sameValue10minApart_accepted() {
        // :: Setup
        BgReading.deleteALL();
        val ui = new UiBasedCollector();
        val start = JoH.tsl();

        // :: Act & Verify
        assertWithMessage("first reading accepted")
                .that(ui.handleNewValue(start, 100)).isTrue();
        assertWithMessage("same value 10 min later accepted")
                .that(ui.handleNewValue(start + Constants.MINUTE_IN_MS * 10, 100)).isTrue();
    }

    /**
     * Characterization: alternating values at 5-min intervals all accepted.
     * e.g. 100, 110, 100 — each differs from its predecessor.
     */
    @Test
    public void deDupeTest_alternatingValues_allAccepted() {
        // :: Setup
        BgReading.deleteALL();
        val ui = new UiBasedCollector();
        val start = JoH.tsl();

        // :: Act & Verify
        assertWithMessage("reading 1 accepted")
                .that(ui.handleNewValue(start, 100)).isTrue();
        assertWithMessage("different reading 2 accepted")
                .that(ui.handleNewValue(start + Constants.MINUTE_IN_MS * 5, 110)).isTrue();
        assertWithMessage("back to original reading 3 accepted")
                .that(ui.handleNewValue(start + Constants.MINUTE_IN_MS * 10, 100)).isTrue();
    }

    /**
     * Characterization: jam detection rejects after Medtronic threshold (9 repeats).
     * Readings spaced at 10-min intervals to pass dedup but increment jam counter.
     */
    @Test
    public void deDupeTest_jamDetection_rejectsExcessiveRepeats() {
        // :: Setup
        BgReading.deleteALL();
        val ui = new UiBasedCollector();
        ui.lastPackage = "com.medtronic.diabetes.guardian";
        val start = JoH.tsl();

        // :: Act - insert same value 10 times at 10-min intervals
        for (int i = 0; i <= 9; i++) {
            assertWithMessage("reading " + i + " accepted")
                    .that(ui.handleNewValue(start + Constants.MINUTE_IN_MS * 10 * i, 100)).isTrue();
        }

        // :: Verify - 11th same value rejected by jam detection
        assertWithMessage("11th identical value rejected by jam detection")
                .that(ui.handleNewValue(start + Constants.MINUTE_IN_MS * 10 * 10, 100)).isFalse();
    }

    // 1 minute source: identical readings 1 minute apart are all stored
    @Test
    public void deDupeTest_oneMinute_sameValue1minApart_stored() {
        BgReading.deleteALL();
        val ui = new UiBasedCollector();
        ui.lastPackage = "com.syai.tag";
        val start = JoH.tsl();
        for (int i = 0; i < 10; i++) {
            assertWithMessage("reading " + i + " accepted")
                    .that(ui.handleNewValue(start + Constants.MINUTE_IN_MS * i, 100)).isTrue();
        }
        assertWithMessage("all readings stored").that(BgReading.latest(100).size()).isEqualTo(10);
    }

    // 1 minute source: readings arriving slightly under a minute apart are not swallowed
    @Test
    public void deDupeTest_oneMinute_jitter_stored() {
        BgReading.deleteALL();
        val ui = new UiBasedCollector();
        ui.lastPackage = "com.syai.tag";
        long ts = JoH.tsl();
        for (int i = 0; i < 10; i++) {
            ts += Constants.SECOND_IN_MS * (i % 2 == 0 ? 55 : 65);
            assertWithMessage("reading " + i + " accepted")
                    .that(ui.handleNewValue(ts, 100 + (i % 2))).isTrue();
        }
        assertWithMessage("all readings stored").that(BgReading.latest(100).size()).isEqualTo(10);
    }

    // 1 minute source: a repost within the same minute is rejected, whether or not the value changed
    @Test
    public void deDupeTest_oneMinute_repost_rejected() {
        BgReading.deleteALL();
        val ui = new UiBasedCollector();
        ui.lastPackage = "com.syai.tag";
        val start = JoH.tsl();
        assertWithMessage("first reading accepted")
                .that(ui.handleNewValue(start, 100)).isTrue();
        assertWithMessage("same value 20 s later rejected")
                .that(ui.handleNewValue(start + Constants.SECOND_IN_MS * 20, 100)).isFalse();
        assertWithMessage("different value 20 s later rejected")
                .that(ui.handleNewValue(start + Constants.SECOND_IN_MS * 20, 101)).isFalse();
        assertWithMessage("one reading stored").that(BgReading.latest(100).size()).isEqualTo(1);
    }

    // 1 minute source: jam detection still triggers after ~30 minutes of identical values
    @Test
    public void deDupeTest_oneMinute_jamDetection() {
        BgReading.deleteALL();
        val ui = new UiBasedCollector();
        ui.lastPackage = "com.syai.tag";
        val start = JoH.tsl();
        for (int i = 0; i <= 30; i++) {
            assertWithMessage("reading " + i + " accepted")
                    .that(ui.handleNewValue(start + Constants.MINUTE_IN_MS * i, 100)).isTrue();
        }
        assertWithMessage("32nd identical value rejected by jam detection")
                .that(ui.handleNewValue(start + Constants.MINUTE_IN_MS * 31, 100)).isFalse();
    }

    // 1 minute source: broadcasts may be 54 s apart, other sources keep 60 s
    @Test
    public void minBroadcastInterval_oneMinuteSource() {
        BgReading.deleteALL();
        val ui = new UiBasedCollector();
        val start = JoH.tsl();
        ui.lastPackage = "com.syai.tag";
        assertWithMessage("syai reading accepted").that(ui.handleNewValue(start, 100)).isTrue();
        assertWithMessage("syai interval")
                .that(UiBasedCollector.getMinBroadcastInterval()).isEqualTo(Constants.SECOND_IN_MS * 54);
        ui.lastPackage = "com.dexcom.g7";
        assertWithMessage("other reading accepted")
                .that(ui.handleNewValue(start + Constants.MINUTE_IN_MS * 5, 110)).isTrue();
        assertWithMessage("other interval")
                .that(UiBasedCollector.getMinBroadcastInterval()).isEqualTo(Constants.MINUTE_IN_MS);
    }

    // 1 minute source in companion mode: displayed delta is the change over the last ~5 minutes
    @Test
    public void displayDelta_oneMinuteSource_slidingFiveMinutes() {
        BgReading.deleteALL();
        DexCollectionType.setDexCollectionType(DexCollectionType.UiBased);
        val ui = new UiBasedCollector();
        ui.lastPackage = "com.syai.tag";
        val start = JoH.tsl();
        val values = new int[]{100, 100, 100, 100, 100, 110};
        for (int i = 0; i < values.length; i++) {
            assertWithMessage("reading " + i + " accepted")
                    .that(ui.handleNewValue(start + Constants.MINUTE_IN_MS * i, values[i])).isTrue();
        }
        val last = BgReading.last();
        assertWithMessage("sliding 5 minute delta")
                .that(BestGlucose.displayDeltaPerFiveMinutes(last, false)).isWithin(0.01).of(10);

        // other data sources keep the last two readings scaled to 5 minutes
        DexCollectionType.setDexCollectionType(DexCollectionType.DexcomG5);
        assertWithMessage("last two readings scaled to 5 minutes")
                .that(BestGlucose.displayDeltaPerFiveMinutes(last, false)).isWithin(0.01).of(50);
    }

    // 1 minute source: after a gap, the value from before the gap is ignored until the value changes
    @Test
    public void deDupeTest_oneMinute_unchangedAfterGap_ignored() {
        BgReading.deleteALL();
        val ui = new UiBasedCollector();
        ui.lastPackage = "com.syai.tag";
        val start = JoH.tsl();
        assertWithMessage("reading before gap accepted").that(ui.handleNewValue(start, 130)).isTrue();
        assertWithMessage("same value after 30 min gap ignored")
                .that(ui.handleNewValue(start + Constants.MINUTE_IN_MS * 30, 130)).isFalse();
        assertWithMessage("same value a minute later still ignored")
                .that(ui.handleNewValue(start + Constants.MINUTE_IN_MS * 31, 130)).isFalse();
        assertWithMessage("changed value accepted")
                .that(ui.handleNewValue(start + Constants.MINUTE_IN_MS * 32, 158)).isTrue();
        assertWithMessage("same value a minute after that accepted")
                .that(ui.handleNewValue(start + Constants.MINUTE_IN_MS * 33, 158)).isTrue();
    }

    // 1 minute source: one missed minute is not a gap, so an unchanged value is accepted
    @Test
    public void deDupeTest_oneMinute_unchangedAfterOneMissedMinute_accepted() {
        BgReading.deleteALL();
        val ui = new UiBasedCollector();
        ui.lastPackage = "com.syai.tag";
        val start = JoH.tsl();
        assertWithMessage("first reading accepted").that(ui.handleNewValue(start, 130)).isTrue();
        assertWithMessage("same value 2 min later accepted")
                .that(ui.handleNewValue(start + Constants.MINUTE_IN_MS * 2, 130)).isTrue();
    }

    // 1 minute source in companion mode: the displayed slope and arrow follow the ~5 minute change too
    @Test
    public void displaySlope_oneMinuteSource_slidingFiveMinutes() {
        xdrip.setContextAlways(RuntimeEnvironment.application);
        BgReading.deleteALL();
        DexCollectionType.setDexCollectionType(DexCollectionType.UiBased);
        val ui = new UiBasedCollector();
        ui.lastPackage = "com.syai.tag";
        val start = JoH.tsl() - Constants.MINUTE_IN_MS * 5;
        val values = new int[]{100, 102, 104, 106, 107, 108}; // last minute +1, last 5 minutes +8
        for (int i = 0; i < values.length; i++) {
            assertWithMessage("reading " + i + " accepted")
                    .that(ui.handleNewValue(start + Constants.MINUTE_IN_MS * i, values[i])).isTrue();
        }
        val dg = BestGlucose.getDisplayGlucose();
        assertWithMessage("display glucose").that(dg).isNotNull();
        assertWithMessage("slope per minute over 5 minutes")
                .that(dg.slope * Constants.MINUTE_IN_MS).isWithin(0.01).of(1.6);
        assertWithMessage("trend name from the 5 minute slope")
                .that(dg.delta_name).isEqualTo(BgReading.slopeName(1.6));
    }

    // ===== Reconnecting to notifications =====

    private static final String RECONNECT_TRIGGER = "com.eveningoutpost.dexdrip.NotificationReconnectTrigger";

    private static void setNotificationAccess(final boolean granted) {
        val context = xdrip.getAppContext();
        Settings.Secure.putString(context.getContentResolver(), "enabled_notification_listeners",
                granted ? new ComponentName(context, UiBasedCollector.class).flattenToString() : "");
    }

    private static int enabledSetting(final String className) {
        val context = xdrip.getAppContext();
        return context.getPackageManager().getComponentEnabledSetting(new ComponentName(context, className));
    }

    // the trigger has to be in the manifest or the system rejects changing it, and must never be usable from outside
    @Test
    public void reconnectTrigger_isInManifest() throws Exception {
        val context = xdrip.getAppContext();
        val info = context.getPackageManager().getActivityInfo(new ComponentName(context, RECONNECT_TRIGGER),
                PackageManager.MATCH_DISABLED_COMPONENTS);
        assertWithMessage("disabled by default").that(info.enabled).isFalse();
        assertWithMessage("not exported").that(info.exported).isFalse();
    }

    // with access but not connected, each attempt changes the trigger and never the listener itself
    @Test
    public void reconnect_whenDisconnected_changesTriggerOnly() {
        DexCollectionType.setDexCollectionType(DexCollectionType.UiBased);
        setNotificationAccess(true);

        UiBasedCollector.reconnect();
        assertWithMessage("first attempt").that(enabledSetting(RECONNECT_TRIGGER))
                .isEqualTo(PackageManager.COMPONENT_ENABLED_STATE_ENABLED);

        UiBasedCollector.reconnect();
        assertWithMessage("second attempt straight away is rate limited").that(enabledSetting(RECONNECT_TRIGGER))
                .isEqualTo(PackageManager.COMPONENT_ENABLED_STATE_ENABLED);

        JoH.clearRatelimit("companion-reconnect");
        UiBasedCollector.reconnect();
        assertWithMessage("second attempt later").that(enabledSetting(RECONNECT_TRIGGER))
                .isEqualTo(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT);

        assertWithMessage("listener untouched").that(enabledSetting(UiBasedCollector.class.getName()))
                .isEqualTo(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT);
    }

    // nothing is done while connected, without notification access or when the companion app is not the data source
    @Test
    public void reconnect_whenNotNeeded_doesNothing() {
        val ui = new UiBasedCollector();

        DexCollectionType.setDexCollectionType(DexCollectionType.UiBased);
        setNotificationAccess(true);
        ui.onListenerConnected();
        UiBasedCollector.reconnect();
        UiBasedCollector.immortality();
        assertWithMessage("connected").that(enabledSetting(RECONNECT_TRIGGER))
                .isEqualTo(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT);

        ui.onListenerDisconnected();
        setNotificationAccess(false);
        UiBasedCollector.reconnect();
        UiBasedCollector.immortality();
        assertWithMessage("no access").that(enabledSetting(RECONNECT_TRIGGER))
                .isEqualTo(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT);

        setNotificationAccess(true);
        DexCollectionType.setDexCollectionType(DexCollectionType.NSEmulator);
        UiBasedCollector.reconnect();
        UiBasedCollector.immortality();
        assertWithMessage("other data source").that(enabledSetting(RECONNECT_TRIGGER))
                .isEqualTo(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT);

        assertWithMessage("no check scheduled").that(Inevitable.waiting("companion-reconnect")).isFalse();
    }

    // the regular check only schedules an attempt, to let the system connect us itself first
    @Test
    public void immortality_whenDisconnected_schedulesReconnect() {
        DexCollectionType.setDexCollectionType(DexCollectionType.UiBased);
        setNotificationAccess(true);
        UiBasedCollector.immortality();
        assertWithMessage("check scheduled").that(Inevitable.waiting("companion-reconnect")).isTrue();
        assertWithMessage("not attempted yet").that(enabledSetting(RECONNECT_TRIGGER))
                .isEqualTo(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT);
        Inevitable.kill("companion-reconnect");
    }

    private static ShadowNotificationManager notifications() {
        return Shadows.shadowOf(xdrip.getAppContext().getSystemService(NotificationManager.class));
    }

    private static Notification reconnectAlert() {
        return notifications().getNotification(Constants.COMPANION_APP_DISCONNECTED_ID);
    }

    private static void attemptReconnect(final int times) {
        for (int i = 0; i < times; i++) {
            JoH.clearRatelimit("companion-reconnect");
            UiBasedCollector.reconnect();
        }
    }

    // after three failed attempts an alert is shown, which opens the notification access settings
    @Test
    public void reconnect_whenItKeepsFailing_showsAlert() {
        DexCollectionType.setDexCollectionType(DexCollectionType.UiBased);
        setNotificationAccess(true);

        attemptReconnect(3);
        assertWithMessage("no alert while still trying").that(reconnectAlert()).isNull();

        attemptReconnect(1);
        val alert = reconnectAlert();
        assertWithMessage("alert after three failed attempts").that(alert).isNotNull();
        assertWithMessage("tapping it").that(Shadows.shadowOf(alert.contentIntent).getSavedIntent().getAction())
                .isEqualTo("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS");

        xdrip.getAppContext().getSystemService(NotificationManager.class).cancelAll(); // dismissed by the user
        attemptReconnect(3);
        assertWithMessage("does not come straight back").that(reconnectAlert()).isNull();
    }

    // connecting removes the alert and the next time we are disconnected starts again from the beginning
    @Test
    public void onListenerConnected_removesAlertAndStartsAgain() {
        DexCollectionType.setDexCollectionType(DexCollectionType.UiBased);
        setNotificationAccess(true);
        val ui = new UiBasedCollector();
        attemptReconnect(4);
        assertWithMessage("alert shown").that(reconnectAlert()).isNotNull();

        ui.onListenerConnected();
        assertWithMessage("removed when connected").that(reconnectAlert()).isNull();

        ui.onListenerDisconnected();
        attemptReconnect(3);
        assertWithMessage("no alert while trying again").that(reconnectAlert()).isNull();
        attemptReconnect(1);
        assertWithMessage("alert shown again").that(reconnectAlert()).isNotNull();
    }

}
