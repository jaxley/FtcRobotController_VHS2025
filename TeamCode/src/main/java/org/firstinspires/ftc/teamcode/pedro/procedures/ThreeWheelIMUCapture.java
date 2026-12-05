package org.firstinspires.ftc.teamcode.pedro.procedures;

import com.qualcomm.hardware.rev.RevHubOrientationOnRobot;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * One Three Wheel + IMU measurement set on this Control Hub, scoped to the active hardware
 * configuration. Serializes to the same JSON shape as {@link ThreeWheelCapture} (same Step and
 * Reading types, same field names) so the tuner page renders it with the same cards; the IMU
 * setup values ride along as extra fields the page ignores.
 */
final class ThreeWheelIMUCapture {
    final String profile;
    final List<String> ports;
    final String imuName;
    final RevHubOrientationOnRobot.LogoFacingDirection logoDirection;
    final RevHubOrientationOnRobot.UsbFacingDirection usbDirection;
    final double distance;
    final double podSeparation;
    final double strafePodDistance;
    final long createdAt = System.currentTimeMillis();
    final String build;
    final Map<ThreeWheelCapture.Step, ThreeWheelCapture.Reading> readings = new EnumMap<>(ThreeWheelCapture.Step.class);
    ThreeWheelCapture.Step selected = ThreeWheelCapture.Step.LEFT;
    long updatedAt = createdAt;
    boolean complete;

    ThreeWheelIMUCapture(String profile, List<String> ports, String imuName,
                         RevHubOrientationOnRobot.LogoFacingDirection logoDirection,
                         RevHubOrientationOnRobot.UsbFacingDirection usbDirection,
                         double distance, double podSeparation, double strafePodDistance, String build) {
        this.profile = profile;
        this.ports = List.copyOf(ports);
        this.imuName = imuName;
        this.logoDirection = logoDirection;
        this.usbDirection = usbDirection;
        this.distance = distance;
        this.podSeparation = podSeparation;
        this.strafePodDistance = strafePodDistance;
        this.build = build;
    }

    boolean valid(ThreeWheelCapture.Step step) {
        ThreeWheelCapture.Reading reading = readings.get(step);
        return reading != null && !reading.stale;
    }

    ThreeWheelCapture.Step next() {
        for (ThreeWheelCapture.Step step : ThreeWheelCapture.Step.values()) {
            if (step != ThreeWheelCapture.Step.SETUP && !valid(step)) return step;
        }
        return ThreeWheelCapture.Step.TURN;
    }

    void accept(ThreeWheelCapture.Step step, ThreeWheelCapture.Reading reading) {
        readings.put(step, reading);
        if (step.isPush()) {
            markStale(ThreeWheelCapture.Step.LEFT_OFFSET);
            markStale(ThreeWheelCapture.Step.RIGHT_OFFSET);
        }
        if (step != ThreeWheelCapture.Step.TURN) markStale(ThreeWheelCapture.Step.TURN);
        complete = false;
        updatedAt = System.currentTimeMillis();
        selected = next();
    }

    static String blockedBy(ThreeWheelCapture.Step step, ThreeWheelIMUCapture capture) {
        if (step == ThreeWheelCapture.Step.SETUP) return "";
        if (capture == null) return "Complete Setup first";
        if (step.isPush()) return "";
        if (!capture.valid(ThreeWheelCapture.Step.LEFT) || !capture.valid(ThreeWheelCapture.Step.RIGHT)
                || !capture.valid(ThreeWheelCapture.Step.STRAFE)) {
            return "Needs all three pushes";
        }
        if (step == ThreeWheelCapture.Step.TURN
                && (!capture.valid(ThreeWheelCapture.Step.LEFT_OFFSET) || !capture.valid(ThreeWheelCapture.Step.RIGHT_OFFSET))) {
            return "Needs both offsets";
        }
        return "";
    }

    private void markStale(ThreeWheelCapture.Step step) {
        ThreeWheelCapture.Reading reading = readings.get(step);
        if (reading != null) reading.stale = true;
    }
}
