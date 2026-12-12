package org.firstinspires.ftc.teamcode.robot;

import com.bylazar.configurables.annotations.Configurable;
import com.qualcomm.robotcore.util.Range;
import com.qualcomm.robotcore.hardware.DcMotor;
import com.qualcomm.robotcore.hardware.DcMotorEx;
import com.qualcomm.robotcore.hardware.Gamepad;
import com.qualcomm.robotcore.hardware.PIDFCoefficients;
import com.qualcomm.robotcore.hardware.Servo;
import com.qualcomm.robotcore.hardware.configuration.typecontainers.MotorConfigurationType;
import com.qualcomm.robotcore.util.ElapsedTime;

import org.firstinspires.ftc.teamcode.utils.DButton;
import org.firstinspires.ftc.teamcode.utils.TelemetryMirror;

import java.lang.Math;

@Configurable
public class Shooter {
    public static final String STOPPED = "stopped";
    public static final String FIRING = "firing";
    public static final String SUBSYSTEM_NAME = "Shooter";
    public static final String FLYWHEEL = "Flywheel";
    public static final String STARTED = "started";
    public static final String INITIALIZED = "initialized";
    private static final int SHOOTER_FLYWHEEL_DIRECTION = -1; // with unspecified motor, negative power moves the wheel clockwise
    private final DcMotorEx flywheel;
    private final Servo fireServo;

    private boolean initialized = false;

    // Setpoint ceiling: the motor's max RPM from its Driver Station configuration
    // (goBILDA 6000 RPM @ 28 ticks/rev), read once from the hardware. Clipping keeps the
    // setpoint positive and within what the motor can actually spin.
    final double flywheelMaxRpm;

    // The flywheel setpoint, like a thermostat's target temperature: the closed loop in the
    // motor controller (setVelocity under RUN_USING_ENCODER) turns power up and down until
    // the measured speed reaches it. Motor-shaft RPM, so the ceiling is flywheelMaxRpm.
    double flywheelTargetRpm = 3750;

    private static final double MIN_FLYWHEEL_RPM = 1000;
    private static final double FLYWHEEL_RPM_STEP = 50;
    final double FLYWHEEL_RPM_2_CLICKS_PER_SECOND_CONVERSION = (double) 28 /60;
    private double targetVelocity = flywheelTargetRpm
            * FLYWHEEL_RPM_2_CLICKS_PER_SECOND_CONVERSION;

    private int lastFlywheelPosition = 0;
    private boolean use_encoder = true;

    // Fire-servo positions, per robot: fire() opens the passage (fireUpPos), reset()
    // parks it closed (fireDownPos). Alpha values verified on the robot 2026-11-14 via
    // the servo-bench test. Beta uses last year's positions - NOT yet bench-verified with
    // the current servo direction wiring; check "will not hold fire" on first run.
    public static double ALPHA_FIRE_POS = 0.38; // Value currently too small
    public static double ALPHA_REST_POS = 0.45;
    public static double ALPHA_MID_POS = 0.4; // Value currently too small
    private static final double BETA_FIRE_POS = 0.35;
    private static final double BETA_REST_POS = 0.15;
    private static final double BETA_MID_POS = 0.2;

    public static double fireUpPos;    // commanded by fire()
    public static double fireDownPos;  // commanded by reset()
    public static double fireMidPos; // commanded by calculateServoSinPosition()

    // Fire-servo state: fire() opens the passage and the servo oscillates between
    // fireUpPos and fireMidPos until reset() is told to close it, which stops the
    // oscillation and parks the servo at fireDownPos. The flag is the single source
    // of truth (position comparisons miss, e.g., a mid-swing position).
    private boolean fireServoOpen = false;

    // Oscillation phase runs on its own timer so the teleop fire-hold timer (reset
    // every loop while the button is held) can't restart the sine wave each loop.
    private static final double FIRE_OSC_PERIOD_MS = 300; // one full open<->mid swing
    private final ElapsedTime oscTimer = new ElapsedTime();

    final double firePeriodMs = 100; // ms
    private final ElapsedTime fireTimer = new ElapsedTime();
    double fireTime = 0;
    private static final double LOOP_LAG_WARN_MS = 100; // loop slower than this can swallow brief fire presses
    private final ElapsedTime loopTimer = new ElapsedTime();
    private static ElapsedTime stopWatch = new ElapsedTime();
    final double triggerDZ = 0.25;
    //control vars
    boolean flywheelRunning = false;
    // True between startFlywheel() and stopFlywheel()/killFlywheel() in ANY mode:
    // teleop's flywheelRunning flag is only set inside the TELEOP_MODE gate, so autos
    // need this commanded-state signal instead.
    private boolean flywheelCommanded = false;

    DButton fireButton = new DButton();

    DButton dpadUp = new DButton();
    DButton dpadDown = new DButton();
    private PIDFCoefficients defaultPidCoefficients;

    private static final double MIN_TARGET_TPS = 100;   // don't sign-check tiny targets
    private static final double WRONG_DIR_TPS  = 50;    // ignore noise below this speed
    private static final double WRONG_DIR_MS   = 300;   // sign mismatch allowed before kill
    private static final double STALL_FRACTION = 0.25;  // "responding" = ≥25% of target
    private static final double STALL_MS       = 4000;  // grace for normal spool-up (~2s)
    private boolean flywheelFaulted = false;
    private final ElapsedTime faultTimer = new ElapsedTime();

    public Shooter(DcMotorEx flywheel, Servo fireServo, RobotBase.RobotId robotId) {
        this.flywheel = flywheel;
        this.fireServo = fireServo;
        this.flywheelMaxRpm = 6000;
        boolean beta = robotId == RobotBase.RobotId.BETABOT;
        this.fireUpPos = beta ? BETA_FIRE_POS : ALPHA_FIRE_POS;      // UNKNOWN falls to Alpha: safe default
        this.fireDownPos = beta ? BETA_REST_POS : ALPHA_REST_POS;
        this.fireMidPos = beta ? BETA_MID_POS : ALPHA_MID_POS;
        // Keep the config-default direction (FORWARD): verified on AlphaBot
        // 2026-11-14 via the servo-bench test — fireUpPos opens/fire, fireDownPos closes/rest.
        // A REVERSE override here mirrors both ends and the servo will not hold fire.
    }

    private void killFlywheel(TelemetryMirror tm, String reason) {
        // CRITICAL: leave velocity mode FIRST. setVelocity(0) would NOT stop a
        // rail-locked loop — target 0 vs measured -2060 still commands 100% power.
        flywheel.setMode(DcMotor.RunMode.RUN_WITHOUT_ENCODER);
        flywheel.setPower(0);  // ZeroPowerBehavior.BRAKE gives active braking
        flywheelCommanded = false;
        flywheelFaulted = true;
        tm.addData("FLYWHEEL FAULT", reason);
    }

    private void flywheelFailsafe(TelemetryMirror tm) {

        double target = this.targetVelocity;
        double actual = flywheel.getVelocity();

        boolean wrongDir = Math.abs(target) > MIN_TARGET_TPS
                && Math.abs(actual) > WRONG_DIR_TPS
                && Math.signum(actual) != Math.signum(target);        // catches both rail traps

        boolean stalled = Math.abs(target) > MIN_TARGET_TPS
                && Math.abs(actual) < STALL_FRACTION * Math.abs(target); // dead motor/encoder

        if (wrongDir || stalled) {
            if (faultTimer.milliseconds() > (wrongDir ? WRONG_DIR_MS : STALL_MS)) {
                use_encoder = false; // failsafe to stop using encoder
            }
        } else {
            faultTimer.reset();  // healthy this loop
        }
    }


    private void init(TelemetryMirror telemetryMirror) {
        flywheel.setMode(DcMotor.RunMode.STOP_AND_RESET_ENCODER);
        flywheel.setMode(use_encoder ? DcMotor.RunMode.RUN_USING_ENCODER : DcMotor.RunMode.RUN_WITHOUT_ENCODER);
        flywheel.setZeroPowerBehavior(DcMotor.ZeroPowerBehavior.BRAKE);
        reset(telemetryMirror); // Ensure firing servo at the starting position
        initialized = true;
        telemetryMirror.addData(SUBSYSTEM_NAME, INITIALIZED + ": " +
                (TELEOP_MODE ? "TeleOp Mode" : "Auto Mode"));
        defaultPidCoefficients = flywheel.getPIDFCoefficients(DcMotor.RunMode.RUN_USING_ENCODER);
    }

    @Configurable
    public static class PID {
        static double P = 6;
        static double I = 0;
        static double D = 0;
        static double F = 14.48;
    }

    private void logMotorAttributes(DcMotorEx flywheel, TelemetryMirror telemetryMirror)
    {
        MotorConfigurationType type = flywheel.getMotorType();
        telemetryMirror.addData("motor type", type.getName());
        telemetryMirror.addData("xmlTag", type.getXmlTag());
        telemetryMirror.addData("ticksPerRev", type.getTicksPerRev());
        telemetryMirror.addData("gearing", type.getGearing());
        telemetryMirror.addData("maxRPM", type.getMaxRPM());
        telemetryMirror.addData("orientation", type.getOrientation());
        telemetryMirror.addData("measured direction", flywheel.getDirection());
        if (use_encoder) {
            telemetryMirror.addData("active PIDF", flywheel.getPIDFCoefficients(DcMotor.RunMode.RUN_USING_ENCODER));
        }
    }

    private void getVelocityUsingEncoder(DcMotorEx flywheel, TelemetryMirror telemetryMirror)
    {
        // this calculates the velocity using the encoder. This *should* be consistent with what getVelocity()
        // observes
        double loopSeconds = stopWatch.seconds();
        stopWatch.reset();
        double velocity = (flywheel.getCurrentPosition() - lastFlywheelPosition) / loopSeconds;
        lastFlywheelPosition = flywheel.getCurrentPosition();

        telemetryMirror.addData("Calculated Velocity", velocity);
    }

    public void run(Gamepad gamepad, TelemetryMirror telemetryMirror) {
        if (!initialized) {
            init(telemetryMirror);
        }
        if (use_encoder) {
            flywheel.setPIDFCoefficients(DcMotor.RunMode.RUN_USING_ENCODER, new PIDFCoefficients(PID.P, PID.I, PID.D, PID.F));
        } else if (flywheel.getMode() == DcMotor.RunMode.RUN_USING_ENCODER) {
            flywheel.setMode(DcMotor.RunMode.RUN_WITHOUT_ENCODER);
        }

        telemetryMirror.addData(SUBSYSTEM_NAME, STARTED);
        //double lastMillis = getRuntime();

        if (TELEOP_MODE) {
            dpadUp.update(gamepad.dpad_up);
            dpadDown.update(gamepad.dpad_down);
            // dpad up and down nudge the setpoint by FLYWHEEL_RPM_STEP
            if (dpadUp.pressed()) {
                flywheelTargetRpm = Range.clip(flywheelTargetRpm + FLYWHEEL_RPM_STEP, MIN_FLYWHEEL_RPM, flywheelMaxRpm);
            } else if (dpadDown.pressed()) {
                flywheelTargetRpm = Range.clip(flywheelTargetRpm - FLYWHEEL_RPM_STEP, MIN_FLYWHEEL_RPM, flywheelMaxRpm);
            }

            flywheelRunning = (gamepad.left_trigger > triggerDZ);
            if (flywheelRunning) {
                startFlywheel(telemetryMirror, flywheelTargetRpm);
                flywheelFailsafe(telemetryMirror);
            } else {
                stop(telemetryMirror);
                faultTimer.reset();
            }

            telemetryMirror.addData("Flywheel setpoint", String.format("%.0f RPM", flywheelTargetRpm));
            telemetryMirror.addData("Flywheel speed", String.format("%.0f RPM",
                    Math.abs(flywheel.getVelocity()) / FLYWHEEL_RPM_2_CLICKS_PER_SECOND_CONVERSION));
        }

        // Don't bind keys unless in teleop.
        if (TELEOP_MODE) {
            double loopMs = loopTimer.milliseconds();
            loopTimer.reset();
            if (loopMs > LOOP_LAG_WARN_MS) {
                telemetryMirror.addData("WARNING", String.format(
                        "Shooter loop took %.0f ms (>%.0f ms): a quick tap of the fire button can be missed", loopMs, LOOP_LAG_WARN_MS));
            }
            fireButton.update(gamepad.x);
            telemetryMirror.addData("Fire Button", fireButton.isHeld() ? "held" : "-");
            telemetryMirror.addData("Fire Servo Pos", fireServo.getPosition());

            // Keep the passage open the whole time the button is held, then keep it
            // open until firePeriodMs has elapsed since the LAST fire command, using
            // a dedicated timer. Measuring the hold with time-between-loops breaks
            // when the opmode loop runs slower than the hold period: the next loop
            // exhausts the budget and immediately resets.
            if (fireButton.isHeld()) {
                fire(telemetryMirror);
                fireTimer.reset();
            } else if (fireServoOpen && fireTimer.milliseconds() >= firePeriodMs) {
                reset(telemetryMirror);
            } else if (!fireButton.isHeld()) {
                spinFlywheel();
            }
        }

        // While the passage is open, oscillate the fire servo between open and mid.
        // Outside the TELEOP_MODE gate so autos that call run() each loop get the
        // same wiggling feed. reset() clears the flag and parks the servo closed.
        if (fireServoOpen) {
            fireServo.setPosition(calculateServoSinPosition(oscTimer));
        }
       // fireTime -= getRuntime() - lastMillis;
    }

    public void stop(TelemetryMirror telemetry) {
        stopFlywheel(telemetry);
    }

    public boolean readyToFire(TelemetryMirror telemetryMirror) {
        // Compare targetVelocity to current velocity - when within tolerance, it's up to expected speed
        double error = Math.abs((targetVelocity - flywheel.getVelocity())/ targetVelocity);
        telemetryMirror.addData("Flywheel error", error);
        return error <= 0.1;
    }

    public void stopFlywheel(TelemetryMirror telemetryMirror) {
        telemetryMirror.addData(FLYWHEEL, STOPPED);
        //flywheel.setVelocity(0);
        flywheel.setPower(0);
        flywheelCommanded = false;
    }

    /** True while the flywheel has been commanded to run (any mode, until stopped or killed). */
    public boolean isFlywheelRunning() {
        return flywheelCommanded;
    }

    /**
     * Sets the teleop flywheel setpoint (motor-shaft RPM), clipped to the range startFlywheel
     * enforces. The Flywheel Calibration OpMode sets the team setpoint to validate the
     * closed loop reaches it.
     */
    public void setFlywheelTargetRpm(double targetRpm) {
        this.flywheelTargetRpm = Range.clip(targetRpm, MIN_FLYWHEEL_RPM, flywheelMaxRpm);
    }

    public void startFlywheel(TelemetryMirror telemetryMirror) {
        startFlywheel(telemetryMirror, flywheelTargetRpm);
    }

    public void startFlywheel(TelemetryMirror telemetryMirror, double targetRpm) {
        targetRpm = Range.clip(targetRpm, MIN_FLYWHEEL_RPM, flywheelMaxRpm);  // com.qualcomm.robotcore.util.Range
        telemetryMirror.addData(FLYWHEEL, String.format("%.0f RPM", targetRpm));
        this.targetVelocity = targetRpm * FLYWHEEL_RPM_2_CLICKS_PER_SECOND_CONVERSION * SHOOTER_FLYWHEEL_DIRECTION;
        telemetryMirror.addData("use_encoder",use_encoder);
        if (use_encoder) {
            telemetryMirror.addData("Target Velocity: ", targetVelocity);
            telemetryMirror.addData("Measured Velocity: ", flywheel.getVelocity());
            flywheel.setVelocity(targetVelocity);
        } else {
            // Failsafe fallback: the setpoint as a fraction of the motor's max RPM, mapped
            // onto the 0-1 power range.
            double power = Range.clip(targetRpm / flywheelMaxRpm, 0.0, 1.0);
            telemetryMirror.addData("Target Power: ", power);
            flywheel.setPower(power);
            telemetryMirror.addData("Measured Power: ", flywheel.getPower());
        }
        flywheelCommanded = true;
    }

    public double calculateServoSinPosition(ElapsedTime time) {
        // Phase in radians: one full open<->mid swing every FIRE_OSC_PERIOD_MS.
        // (Passing milliseconds straight into Math.sin gives a ~318 Hz wave — the
        // servo just sees noise; the argument must be scaled to radians.)
        double phase = 2 * Math.PI * time.milliseconds() / FIRE_OSC_PERIOD_MS;

        // calculate each term of |(b-a)/2|sin(x+(pi/2))+((b+a)/2)
        double termOne = Math.abs((this.fireUpPos - this.fireMidPos) / 2);
        double termTwo = Math.sin(phase + (Math.PI / 2));
        double termThree = (this.fireUpPos + this.fireMidPos) / 2;

        // calculate the terms and return it
        return (termOne * termTwo) + termThree;
    }

    public void spinFlywheel() {
        this.targetVelocity = flywheelTargetRpm / 2 * SHOOTER_FLYWHEEL_DIRECTION;

        if (use_encoder) {
            flywheel.setVelocity(targetVelocity);
        }
    }

    public void fire(TelemetryMirror telemetryMirror) {
        telemetryMirror.addData(SUBSYSTEM_NAME, FIRING);
        fireTime = firePeriodMs;
        if (!fireServoOpen) {
            // Open the passage and start the oscillation at the top of its swing
            // (phase 0 evaluates to fireUpPos). Re-fire while already open is a
            // no-op for the servo so the sine wave keeps running uninterrupted.
            fireServoOpen = true;
            oscTimer.reset();
            fireServo.setPosition(fireUpPos);
        }
    }

    public void reset(TelemetryMirror telemetryMirror) {
        telemetryMirror.addData(SUBSYSTEM_NAME, "reset");
        fireServoOpen = false;
        fireServo.setPosition(fireDownPos);
    }

    private boolean TELEOP_MODE = true;
    public Shooter withAutonomousMode(TelemetryMirror telemetryMirror) {
        enableAutonomousMode(telemetryMirror);
        return this;
    }

    private void enableAutonomousMode(TelemetryMirror telemetryMirror) {
        TELEOP_MODE = false;
    }
}
