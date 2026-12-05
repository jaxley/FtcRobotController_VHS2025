package org.firstinspires.ftc.teamcode.pedro.procedures;

import android.content.Context;
import android.content.SharedPreferences;

import org.firstinspires.ftc.robotcore.internal.system.AppUtil;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Commits accepted IMU readings before advancing the operator to the next step, in its own
 * namespace so the IMU history never mixes with the ThreeWheelTuner sets.
 */
final class ThreeWheelIMUStore {
    static final String PREFERENCES = "team3861-three-wheel-imu-v1";
    private final SharedPreferences preferences;

    ThreeWheelIMUStore() {
        Context context = AppUtil.getDefContext();
        preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
    }

    List<ThreeWheelIMUCapture> load(String profile) {
        return decode(preferences.getString(profile, "[]"));
    }

    static List<ThreeWheelIMUCapture> decode(String data) {
        return new ArrayList<>(Arrays.asList(ThreeWheelStore.JSON.fromJson(data, ThreeWheelIMUCapture[].class)));
    }

    void save(String profile, List<ThreeWheelIMUCapture> sets) throws IOException {
        if (!preferences.edit().putString(profile, ThreeWheelStore.JSON.toJson(sets)).commit()) {
            throw new IOException("Control Hub storage did not confirm the save.");
        }
    }
}
