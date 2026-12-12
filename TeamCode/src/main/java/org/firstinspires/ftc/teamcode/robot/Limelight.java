package org.firstinspires.ftc.teamcode.robot;

import com.pedropathing.follower.Follower;
import com.pedropathing.math.Pose;
import com.qualcomm.hardware.limelightvision.LLResult;
import com.qualcomm.hardware.limelightvision.LLResultTypes;
import com.qualcomm.hardware.limelightvision.Limelight3A;
import com.qualcomm.robotcore.hardware.Gamepad;
import com.qualcomm.robotcore.hardware.HardwareMap;
import com.qualcomm.robotcore.util.RobotLog;

import org.firstinspires.ftc.robotcore.external.navigation.Pose3D;
import org.firstinspires.ftc.teamcode.utils.DButton;
import org.firstinspires.ftc.teamcode.utils.TelemetryMirror;

import java.util.List;
import java.util.Optional;

public class Limelight {
    public static final String SUBSYSTEM_NAME = "Limelight";

    final double KP_TURN = 0.035;
    final double MIN_TURN_POWER = 0.15;
    final double MAX_TURN_POWER = 0.45;
    final double TARGET_TOLERANCE_DEG = 1.2;
    final double SEARCH_ROTATION_SPEED = 0.32;

    private final Limelight3A limelight;
    private final Follower follower;
    private boolean initialized = false;
    //private boolean aimedAtGoal = false;
    private final DButton targetingButton = new DButton();
    private final Gamepad trackingGamepad = new Gamepad();

    public Limelight(HardwareMap hardwareMap, Follower follower) {
        this.limelight = hardwareMap.get(Limelight3A.class, RobotConstants.Camera.LIMELIGHT);
        this.follower = follower;
    }

    public void run(Gamepad gamepad, TelemetryMirror telemetryMirror) {
        if (!initialized) {
            init(telemetryMirror);
            return;
        }

        telemetryMirror.addData(SUBSYSTEM_NAME, "started");

        targetingButton.update(gamepad.y);
        telemetryMirror.addData("Limelight targeting active", targetingButton.isHeld());

        LLResult result = limelight.getLatestResult();
        if (targetingButton.isHeld() && result != null && result.isValid()) {
            stop(telemetryMirror);
        } else {
            calculateTargetingVectors(telemetryMirror);
        }
    }

    public void stop(TelemetryMirror telemetryMirror) {
        trackingGamepad.left_stick_x = 0.0f;
        trackingGamepad.left_stick_y = 0.0f;
        trackingGamepad.right_stick_x = 0.0f;
        trackingGamepad.dpad_up = false;

        telemetryMirror.addData(SUBSYSTEM_NAME, "stopped");
    }

    public void shutdownCamera() {
        if (limelight != null && initialized) {
            limelight.stop();
        }
    }

    private void init(TelemetryMirror telemetryMirror) {
        if (limelight == null) return;
        limelight.setPollRateHz(100);
        limelight.pipelineSwitch(0);
        limelight.start();
        initialized = true;
        telemetryMirror.addData(SUBSYSTEM_NAME, "initialized");
    }

    public int numApriltagsSpotted() {
        LLResult result = limelight.getLatestResult();
        if (result == null || !result.isValid()) {
            return -1;
        }

        List<LLResultTypes.FiducialResult> tags = result.getFiducialResults();
        return (tags != null) ? tags.size() : -1;
    }

    public Optional<Boolean> isLookingAtUntiltedGoal() {
        int aprilTagsSeen = numApriltagsSpotted();
        if (aprilTagsSeen == -1) {
            RobotLog.ww("limelight", "Limelight failed to find AprilTags.");
            return Optional.empty();
        }

        return Optional.of(aprilTagsSeen >= 3);
    }

    public Pose getPositionFromTags() {
        LLResult result = limelight.getLatestResult();
        double x = 0, y = 0, heading = 0;

        if (result != null && result.isValid()) {
            Pose3D botpose = result.getBotpose();
            if (botpose != null) {
                x = botpose.getPosition().x;
                y = botpose.getPosition().y;
                heading = botpose.getOrientation().getYaw();
            }
        }

        return new Pose(x, y, Math.toRadians(heading));
    }

    private void calculateTargetingVectors(TelemetryMirror telemetryMirror) {
        trackingGamepad.left_stick_x = 0.0f;
        trackingGamepad.left_stick_y = 0.0f;
        trackingGamepad.dpad_up = true;

        LLResult result = limelight.getLatestResult();
        if (result != null && result.isValid()) {
            aimAt(result.getTx(), telemetryMirror);
        } else {
            searchForTarget(telemetryMirror);
        }
    }

    private void aimAt(double tx, TelemetryMirror telemetryMirror) {

        if (Math.abs(tx) < TARGET_TOLERANCE_DEG) {
            trackingGamepad.right_stick_x = 0.0f;
            return;
        }

        double turnPower = clampTurnPower(tx * KP_TURN);
        setTurnPower(turnPower);
    }

    private void searchForTarget(TelemetryMirror telemetryMirror) {
        telemetryMirror.addData(SUBSYSTEM_NAME + " Tracking", "Lost Sight - Hunting...");
        setTurnPower(SEARCH_ROTATION_SPEED);
    }

    private double clampTurnPower(double turnPower) {
        if (turnPower > 0) {
            turnPower = Math.max(turnPower, MIN_TURN_POWER);
        } else {
            turnPower = Math.min(turnPower, -MIN_TURN_POWER);
        }
        return Math.max(-MAX_TURN_POWER, Math.min(MAX_TURN_POWER, turnPower));
    }

    private void setTurnPower(double turnPower) {
        trackingGamepad.right_stick_x = (float) (-turnPower / PedroPathingMecanumDrive.TURN_MAX_SPEED);
    }

    public boolean isTargetingActive() {
        return targetingButton.isHeld();
    }

    public Gamepad getTrackingGamepad() {
        return trackingGamepad;
    }
}
