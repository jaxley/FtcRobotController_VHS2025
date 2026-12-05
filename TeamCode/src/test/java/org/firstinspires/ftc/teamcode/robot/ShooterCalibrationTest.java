package org.firstinspires.ftc.teamcode.robot;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Pins the calibration-facing seam of {@link Shooter} used by FlywheelCalibrationOpMode's
 * capped/not-capped verdict: what the closed loop commands at full power, and that the
 * power fraction the validation drives is clipped the same way teleop clips it.
 *
 * <p>Constants mirror Shooter's tuning values (they are the spec under test), the same
 * discipline as {@link ShooterFlywheelFailsafeTest}:
 * <ul>
 *   <li>{@code flywheelSpeedRpm = 4414} (motor-shaft RPM)</li>
 *   <li>{@code FLYWHEEL_RPM_2_CLICKS_PER_SECOND_CONVERSION = 28/60}</li>
 *   <li>{@code MIN_FLYWHEEL_RPM = 1000}, setpoint ceiling {@code flywheelSpeedRpm}</li>
 * </ul>
 *
 * <p>The Shooter instances take null motor/servo: nothing under test touches hardware.
 */
@DisplayName("Shooter calibration seam")
public class ShooterCalibrationTest {

    // Mirror of Shooter's tuning constants (the spec under test)
    private static final double FLYWHEEL_SPEED_RPM = 4414;
    private static final double RPM_TO_TICKS_PER_SEC = 28.0 / 60.0;
    private static final double MIN_FLYWHEEL_RPM = 1000;
    private static final double MAX_FLYWHEEL_RPM = 4414;

    @Test
    @DisplayName("full power commands 4414 RPM worth of motor-shaft ticks/s (2060)")
    public void fullPowerTarget_matches4414RpmAt28TicksPerRev() {
        Shooter shooter = new Shooter(null, null, RobotBase.RobotId.ALPHABOT);
        assertEquals(FLYWHEEL_SPEED_RPM * RPM_TO_TICKS_PER_SEC,
                shooter.fullPowerTargetTicksPerSecond(), 1e-9);
    }

    @Test
    @DisplayName("setFlywheelTargetRpm clips to the setpoint range so validation commands the measured max, never more")
    public void setFlywheelTargetRpm_clipsToSetpointRange() {
        Shooter shooter = new Shooter(null, null, RobotBase.RobotId.ALPHABOT);
        shooter.setFlywheelTargetRpm(20000);
        assertEquals(MAX_FLYWHEEL_RPM, shooter.flywheelTargetRpm, 1e-9);
        shooter.setFlywheelTargetRpm(0);
        assertEquals(MIN_FLYWHEEL_RPM, shooter.flywheelTargetRpm, 1e-9);
    }
}
