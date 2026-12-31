package com.eveningoutpost.dexdrip;

import android.content.ComponentName;
import android.content.Intent;
import android.provider.Settings;

import com.eveningoutpost.dexdrip.models.BgReading;
import com.eveningoutpost.dexdrip.models.JoH;
import com.eveningoutpost.dexdrip.models.Sensor;
import com.eveningoutpost.dexdrip.services.UiBasedCollector;
import com.eveningoutpost.dexdrip.utilitymodels.Constants;
import com.eveningoutpost.dexdrip.utilitymodels.Inevitable;
import com.eveningoutpost.dexdrip.utilitymodels.Intents;
import com.eveningoutpost.dexdrip.utilitymodels.Pref;
import com.eveningoutpost.dexdrip.utils.DexCollectionType;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.robolectric.RuntimeEnvironment;

import java.util.function.Supplier;

import static com.google.common.truth.Truth.assertThat;

/**
 * Behavioural tests for glucose entries broadcast to {@link NSEmulatorReceiver}.
 * <p>
 * The receiver handles each broadcast on its own thread, so each test waits until the reading has been saved.
 *
 * @author Asbjørn Aarrestad - 2026.10
 */
public class NSEmulatorReceiverEntriesTest extends RobolectricTestWithConfig {

    private static final long ENTRY_TIME = 1_700_000_000_000L;

    // ===== Setup =====================================================================================================

    @Before
    @Override
    public void setUp() {
        super.setUp();
        xdrip.setContextAlways(RuntimeEnvironment.application); // force re-bind to current Robolectric app
        DexCollectionType.setDexCollectionType(DexCollectionType.NSEmulator);
        Sensor.create(1000);
        BgReading.deleteALL();
    }

    @After
    public void tearDown() {
        BgReading.deleteALL();
        Sensor.stopSensor();
        Pref.removeItem(DexCollectionType.DEX_COLLECTION_METHOD);
    }

    // ===== Entries ===================================================================================================

    /** An sgv entry is saved as a reading with its value and time. */
    @Test
    public void sgvEntryIsSavedAsReading() {
        // :: Act
        receiveEntry("{\"type\":\"sgv\",\"date\":" + ENTRY_TIME + ",\"sgv\":123,\"direction\":\"FortyFiveDown\"}");

        // :: Verify
        BgReading reading = waitFor(BgReading::lastNoSenssor);
        assertThat(reading).isNotNull();
        assertThat(reading.timestamp).isEqualTo(ENTRY_TIME);
        assertThat(reading.calculated_value).isEqualTo(123d);
        assertThat(reading.slopeName()).isEqualTo("FortyFiveDown");
    }

    /** An sgv entry without a direction is saved as flat. */
    @Test
    public void sgvEntryWithoutDirectionIsSavedFlat() {
        // :: Act
        receiveEntry("{\"type\":\"sgv\",\"date\":" + ENTRY_TIME + ",\"sgv\":123}");

        // :: Verify
        BgReading reading = waitFor(BgReading::lastNoSenssor);
        assertThat(reading).isNotNull();
        assertThat(reading.slopeName()).isEqualTo("Flat");
    }

    // ===== Companion mode backfill ===================================================================================

    /** In companion mode, an sgv entry where there is no reading fills the gap. */
    @Test
    public void companionModeSgvEntryInGapIsSaved() {
        // :: Setup
        DexCollectionType.setDexCollectionType(DexCollectionType.UiBased);
        NSEmulatorReceiver.bgReadingInsertFromData(ENTRY_TIME - 10 * Constants.MINUTE_IN_MS, 110, 0, false);

        // :: Act
        receiveEntry("{\"type\":\"sgv\",\"date\":" + ENTRY_TIME + ",\"sgv\":123}");

        // :: Verify
        BgReading reading = waitFor(() -> {
            BgReading last = BgReading.lastNoSenssor();
            return last != null && last.timestamp == ENTRY_TIME ? last : null;
        });
        assertThat(reading).isNotNull();
        assertThat(reading.calculated_value).isEqualTo(123d);
    }

    /** In companion mode, an sgv entry whose minute already has a companion reading, dated a little later, is ignored. */
    @Test
    public void companionModeSgvEntryWithSameMinuteReadingIsIgnored() {
        // :: Setup
        DexCollectionType.setDexCollectionType(DexCollectionType.UiBased);
        NSEmulatorReceiver.bgReadingInsertFromData(ENTRY_TIME + 20 * Constants.SECOND_IN_MS, 110, 0, false);

        // :: Act
        receiveEntry("{\"type\":\"sgv\",\"date\":" + ENTRY_TIME + ",\"sgv\":123}");
        JoH.threadSleep(2000); // the receiver thread has nothing to signal when it ignores an entry

        // :: Verify
        assertThat(BgReading.latest(10, true)).hasSize(1);
        assertThat(BgReading.lastNoSenssor().calculated_value).isEqualTo(110d);
    }

    /** In companion mode, an sgv entry for a single missing minute between companion readings fills it. */
    @Test
    public void companionModeSgvEntryForSingleMissingMinuteIsSaved() {
        // :: Setup - companion readings of the minutes before and after, arriving 20 s after their sensor time
        DexCollectionType.setDexCollectionType(DexCollectionType.UiBased);
        NSEmulatorReceiver.bgReadingInsertFromData(ENTRY_TIME - 40 * Constants.SECOND_IN_MS, 110, 0, false, Constants.SECOND_IN_MS);
        NSEmulatorReceiver.bgReadingInsertFromData(ENTRY_TIME + 80 * Constants.SECOND_IN_MS, 130, 0, false, Constants.SECOND_IN_MS);

        // :: Act
        receiveEntry("{\"type\":\"sgv\",\"date\":" + ENTRY_TIME + ",\"sgv\":123}");

        // :: Verify
        BgReading reading = waitFor(() -> BgReading.readingInRange(ENTRY_TIME, ENTRY_TIME + 1));
        assertThat(reading).isNotNull();
        assertThat(reading.calculated_value).isEqualTo(123d);
        assertThat(BgReading.latest(10, true)).hasSize(3);
    }

    /** In companion mode, a broadcast checks we are still connected to notifications, as nothing else may wake us. */
    @Test
    public void companionModeBroadcastChecksNotificationConnection() {
        // :: Setup
        DexCollectionType.setDexCollectionType(DexCollectionType.UiBased);
        Settings.Secure.putString(xdrip.getAppContext().getContentResolver(), "enabled_notification_listeners",
                new ComponentName(xdrip.getAppContext(), UiBasedCollector.class).flattenToString());

        // :: Act
        receiveEntry("{\"type\":\"sgv\",\"date\":" + ENTRY_TIME + ",\"sgv\":123}");

        // :: Verify
        Boolean scheduled = waitFor(() -> Inevitable.waiting("companion-reconnect") ? true : null);
        Inevitable.kill("companion-reconnect");
        assertThat(scheduled).isTrue();
    }

    // ===== Helpers ===================================================================================================

    private void receiveEntry(String entryJson) {
        Intent intent = new Intent(Intents.XDRIP_PLUS_NS_EMULATOR)
                .putExtra("collection", "entries")
                .putExtra("data", "[" + entryJson + "]");
        new NSEmulatorReceiver().onReceive(xdrip.getAppContext(), intent);
    }

    /** Polls for up to ten seconds, since the receiver works on a thread the test can't join. */
    private static <T> T waitFor(Supplier<T> probe) {
        for (int i = 0; i < 100; i++) {
            T value = probe.get();
            if (value != null) return value;
            JoH.threadSleep(100);
        }
        return probe.get();
    }
}
