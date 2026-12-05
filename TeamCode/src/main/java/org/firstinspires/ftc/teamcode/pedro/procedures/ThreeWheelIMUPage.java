package org.firstinspires.ftc.teamcode.pedro.procedures;

import com.google.gson.JsonObject;

import java.util.List;

/**
 * Same page protocol as {@link ThreeWheelPage} — same prefix and fields so the existing card
 * UI renders it — plus a title naming the IMU tuner.
 */
final class ThreeWheelIMUPage {
    private static final String PREFIX = "team3861-three-wheel:";

    private ThreeWheelIMUPage() {}

    static String description(String phase, ThreeWheelCapture.Step step, ThreeWheelIMUCapture capture,
                              String instruction, ThreeWheelCapture.Reading pending, List<ThreeWheelIMUCapture> history) {
        JsonObject view = new JsonObject();
        view.addProperty("title", "Three Wheel + IMU Tuner");
        view.addProperty("phase", phase);
        view.addProperty("step", step.name());
        view.addProperty("instruction", instruction);
        if (capture != null) view.add("capture", ThreeWheelStore.JSON.toJsonTree(capture));
        if (pending != null) view.add("pending", ThreeWheelStore.JSON.toJsonTree(pending));
        if (history != null) view.add("history", ThreeWheelStore.JSON.toJsonTree(history));
        view.add("log", ThreeWheelStore.JSON.toJsonTree(ThreeWheelLog.recent()));
        return PREFIX + view;
    }
}
