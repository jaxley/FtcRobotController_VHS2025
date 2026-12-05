package org.firstinspires.ftc.teamcode.robot;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.qualcomm.robotcore.hardware.DcMotorEx;
import com.qualcomm.robotcore.hardware.configuration.typecontainers.MotorConfigurationType;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;

/**
 * Pins the calibration-facing seam of {@link Shooter}: the setpoint clipping keeps
 * targets positive and at most the motor's max RPM.
 *
 * <p>Constants mirror Shooter's tuning values (they are the spec under test), the same
 * discipline as {@link ShooterFlywheelFailsafeTest}:
 * <ul>
 *   <li>{@code MIN_FLYWHEEL_RPM = 1000}</li>
 *   <li>setpoint ceiling = motor config maxRPM (6000)</li>
 * </ul>
 *
 * <p>The ceiling is read from the flywheel's {@link MotorConfigurationType#getMaxRPM()} in
 * Shooter's constructor, so tests drive it through a {@link DcMotorEx} proxy whose motor
 * type reports the robot's goBILDA 6000 RPM motor. The servo proxy can be null: the
 * setpoint clip never touches it.
 */
@DisplayName("Shooter calibration seam")
public class ShooterCalibrationTest {

    // Mirror of Shooter's tuning constants (the spec under test)
    private static final double MIN_FLYWHEEL_RPM = 1000;
    private static final double MOTOR_MAX_RPM = 6000;

    /** DcMotorEx proxy whose only real data is the motor config's maxRPM (the clip ceiling). */
    private static DcMotorEx motorWithMaxRpm(double maxRpm) {
        MotorConfigurationType type = new MotorConfigurationType();
        type.setMaxRPM(maxRpm);
        return (DcMotorEx) Proxy.newProxyInstance(
                ShooterCalibrationTest.class.getClassLoader(),
                new Class<?>[] {DcMotorEx.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("getMotorType")) {
                        return type;
                    }
                    return defaultsFor(method.getReturnType());
                });
    }

    private static Object defaultsFor(Class<?> returnType) {
        if (returnType == boolean.class) return false;
        if (returnType == int.class) return 0;
        if (returnType == long.class) return 0L;
        if (returnType == double.class || returnType == float.class) return 0.0;
        return null;
    }

    @Test
    @DisplayName("setFlywheelTargetRpm clips positive, at most the motor's max RPM")
    public void setFlywheelTargetRpm_clipsPositiveToMotorMaxRpm() {
        Shooter shooter = new Shooter(motorWithMaxRpm(MOTOR_MAX_RPM), null, RobotBase.RobotId.ALPHABOT);
        shooter.setFlywheelTargetRpm(20000);
        assertEquals(MOTOR_MAX_RPM, shooter.flywheelTargetRpm, 1e-9);
        shooter.setFlywheelTargetRpm(0);
        assertEquals(MIN_FLYWHEEL_RPM, shooter.flywheelTargetRpm, 1e-9);
    }
}
