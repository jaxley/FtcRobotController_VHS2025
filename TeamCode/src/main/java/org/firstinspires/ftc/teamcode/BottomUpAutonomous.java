package org.firstinspires.ftc.teamcode;

import com.pedropathing.follower.Follower;
import com.pedropathing.paths.Path;
import com.qualcomm.robotcore.eventloop.opmode.OpMode;
import com.qualcomm.robotcore.util.ElapsedTime;

import static com.pedropathing.api.Paths.*;

import org.firstinspires.ftc.teamcode.pedro.Constants;
import org.firstinspires.ftc.teamcode.robot.Poses;
import org.firstinspires.ftc.teamcode.utils.TelemetryMirror;
import org.firstinspires.ftc.teamcode.robot.Shooter;
import org.firstinspires.ftc.teamcode.robot.Intake;
import org.firstinspires.ftc.teamcode.robot.RobotBaseAutonomous;

import java.util.function.Supplier;

@SuppressWarnings({"unused"})
public abstract class BottomUpAutonomous extends PanelsOpMode {
    public static final boolean USE_PANELS = true;
    protected Poses.Alliance alliance;
    //private Supplier<Path> autonomousPath;

    private Poses poses;
    private RobotBaseAutonomous robotBase;
    private Shooter shooter;
    private Intake intake;
    private Path pathToPark;
    boolean running = false;

    private static final double FLYWHEEL_TARGET_RPM = 3750;
    private static final double INTAKE_RUN_SECONDS = 3.0; // Not Calibrated

    private enum State { SHOOTING, PARKING, FINISHED }
    private BottomUpAutonomous.State state = BottomUpAutonomous.State.SHOOTING;

    private final ElapsedTime stateTimer = new ElapsedTime();
    private boolean flywheelStarted = false;
    private boolean passageOpened = false;
    private boolean pathToParkStarted = false;

    protected BottomUpAutonomous() {
        // Required for reflection
    }

    public BottomUpAutonomous(Poses.Alliance alliance) {
        this.alliance = alliance;
    }

    @Override
    public void init() {
        poses = new Poses(alliance);
        follower = Constants.create(hardwareMap);

        // Correctly sets up localizer starting position
        follower.setPose(poses.get(Poses.NamedPose.LOWER_WALL_START));
        follower.update();

        telemetryMirror = new TelemetryMirror(telemetry, USE_PANELS);

        robotBase = RobotBaseAutonomous.getInstance(hardwareMap, telemetryMirror);
        shooter = robotBase.getShooter().withAutonomousMode(telemetryMirror);
        intake = robotBase.getIntake();

        // Set interpolation using .constant() inside the path instantiation
        pathToPark = path(
                curve(poses.get(Poses.NamedPose.LOWER_WALL_START), poses.get(Poses.NamedPose.LOWER_CONTROL_POINT), poses.get(Poses.NamedPose.PARK_LOWER))
        ).tangent();

        super.init();
    }

    @Override
    public void start() {
        telemetryMirror.setTelemetry(telemetry);
        stateTimer.reset();
    }

    @Override
    public void stop() {
        // STOP or a driver-station crash mid-auto: the Follower owns the drive, so
        // zero the motors directly instead of relying on the path state machine.
        if (robotBase != null) {
            shooter.stopFlywheel(telemetryMirror);
            intake.stop(telemetryMirror);
            robotBase.stop(telemetryMirror);
        }
        // Drive is Follower-owned in auto; zero it directly.
        RobotBaseAutonomous.reset();
        stopDriveMotors();
    }

    @Override
    public void loop() {
        follower.update();
        telemetryMirror.update();

        switch (state) {
            case SHOOTING:
                shooter.run(null, telemetryMirror);
                if (follower.isBusy()) {
                    break;
                }
                follower.hold(follower.pose());

                if (!flywheelStarted) {
                    shooter.startFlywheel(telemetryMirror, FLYWHEEL_TARGET_RPM);
                    flywheelStarted = true;
                }
                if (!shooter.readyToFire(telemetryMirror)) {
                    // Flywheel still spooling; do not open the passage or feed yet.
                    break;
                }

                if (!passageOpened) {
                    // Open the fire passage and start the feed window. The servo stays
                    // open while the intake pushes balls up into the shooter; it closes
                    // on shooter.reset() at the PARKING transition.
                    shooter.fire(telemetryMirror);
                    stateTimer.reset();
                    passageOpened = true;
                }

                intake.loadBallToShooter(telemetryMirror);
                if (stateTimer.seconds() >= INTAKE_RUN_SECONDS) {
                    intake.stop(telemetryMirror);
                    shooter.reset(telemetryMirror);
                    state = BottomUpAutonomous.State.PARKING;
                }
                break;

            case PARKING:
                if (!pathToParkStarted) {
                    follower.follow(pathToPark);
                    pathToParkStarted = true;
                } else if (!follower.isBusy()) {
                    follower.hold(follower.pose());
                    state = BottomUpAutonomous.State.FINISHED;
                }
                break;

            case FINISHED:
                shooter.stopFlywheel(telemetryMirror);
                intake.stop(telemetryMirror);
                break;
        }

        /*if (!running) {
            follower.follow(pathToPark.get());
            running = USE_PANELS;
        }*/

        // Correct properties for Pedro 3 telemetry mapping
        telemetryMirror.addData("position", follower.pose());
        telemetryMirror.addData("velocity", follower.velocity());
        telemetryMirror.addData("heading", follower.pose().heading());

        super.loop();
    }
}
