package org.firstinspires.ftc.teamcode;

import static com.pedropathing.api.Paths.curve;
import static com.pedropathing.api.Paths.line;
import static com.pedropathing.api.Paths.path;

import com.pedropathing.paths.Path;
import com.qualcomm.robotcore.util.ElapsedTime;

import org.firstinspires.ftc.teamcode.pedro.Constants;
import org.firstinspires.ftc.teamcode.robot.CollecterState;
import org.firstinspires.ftc.teamcode.robot.FlowerCollection;
import org.firstinspires.ftc.teamcode.robot.Intake;
import org.firstinspires.ftc.teamcode.robot.Limelight;
import org.firstinspires.ftc.teamcode.robot.Poses;
import org.firstinspires.ftc.teamcode.robot.RobotBaseAutonomous;
import org.firstinspires.ftc.teamcode.robot.Shooter;
import org.firstinspires.ftc.teamcode.utils.TelemetryMirror;

import java.util.function.Supplier;

@SuppressWarnings({"unused"})
public class FlowerCollectionAutonomous extends PanelsOpMode {
    public static final boolean USE_PANELS = true;
    protected Poses.Alliance alliance;
    //private Supplier<Path> autonomousPath;
    private Poses poses;
    private RobotBaseAutonomous robotBase;
    private Shooter shooter;
    private Intake intake;
    private Limelight limelight;
    private FlowerCollection flowerCollection;
    private LazySupplier<Path> pathToPark;
    private Path pathToFlower;
    private Path pathToLowerShoot;
    private Path pathToUpperShoot;
    boolean running = false;

    private static final double FLYWHEEL_TARGET_RPM = 3750;
    private static final double INTAKE_RUN_SECONDS = 3.0; // Not Calibrated
    private boolean intakeStarted;
    private boolean doneShooting;

    private enum State { SHOOTING, FLOWER, SHOOTING2, PARKING, FINISHED }
    private FlowerCollectionAutonomous.State state = FlowerCollectionAutonomous.State.SHOOTING;

    private final ElapsedTime stateTimer = new ElapsedTime();
    private boolean flywheelStarted = false;
    private boolean passageOpened = false;
    private boolean pathToParkStarted = false;
    private boolean collectDown = false;
    private boolean started = false;
    private boolean startingSideTipped = false;

    protected FlowerCollectionAutonomous() {
        // Required for reflection
    }

    public FlowerCollectionAutonomous(Poses.Alliance alliance) {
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
        limelight = robotBase.getLimelight();
        flowerCollection = robotBase.getFlowerCollection();

        // Set interpolation using .constant() inside the path instantiation
        pathToFlower = path(
                curve(poses.get(Poses.NamedPose.SHOOTING_LOWER_1), poses.get(Poses.NamedPose.LOWSHOOT_LOWFLWER_CTRL), poses.get(Poses.NamedPose.LOWER_FLOWER))
        ).linear(poses.get(Poses.NamedPose.SHOOTING_LOWER_1), poses.get(Poses.NamedPose.LOWER_FLOWER));
        pathToLowerShoot = path(
                line(poses.get(Poses.NamedPose.LOWER_FLOWER), poses.get(Poses.NamedPose.SHOOTING_LOWER_1))
        ).linear(poses.get(Poses.NamedPose.LOWER_FLOWER), poses.get(Poses.NamedPose.SHOOTING_LOWER_1));
        pathToUpperShoot = path(
                curve(poses.get((Poses.NamedPose.LOWER_FLOWER)), poses.get(Poses.NamedPose.LOWFLWRTOUPRSHOOTCTRL), poses.get(Poses.NamedPose.SHOOTING_UPPER_1))
        ).linear(poses.get((Poses.NamedPose.LOWER_FLOWER)), poses.get(Poses.NamedPose.SHOOTING_UPPER_1));
        pathToPark = new LazySupplier<>(() -> path(
                curve(follower.pose(), poses.get(Poses.NamedPose.LOWER_CONTROL_POINT), poses.get(Poses.NamedPose.PARK_LOWER))
        ).linear(poses.get(Poses.NamedPose.SHOOTING_LOWER_1), poses.get(Poses.NamedPose.PARK_LOWER)));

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
        OpModeStorage.teleOpStartPose = follower.pose();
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
                    shooter.startFlywheel(telemetryMirror);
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
                    startingSideTipped = !limelight.isLookingAtUntiltedGoal().orElse(true);
                    state = FlowerCollectionAutonomous.State.FLOWER;
                    flywheelStarted = false;
                    passageOpened = false;
                }
                break;

            case FLOWER:
                // Follow path to flower.
                if (!started) {
                    follower.follow(pathToFlower);
                    started = true;
                }

                // Lower servo (maybe before reaching flower)
                if (flowerCollection.state() != CollecterState.DOWN && follower.parametricCompletion() >= 0.25) {
                    flowerCollection.down();
                }
                // Intake
                if (!intakeStarted) {
                    intake.loadBallToShooter(telemetryMirror);
                    stateTimer.reset();
                    intakeStarted = true;
                } else {
                    if (stateTimer.seconds() >= INTAKE_RUN_SECONDS * 2) {
                        state = State.SHOOTING2;
                        started = false;
                    }
                }
                // Go to Shooting2
                break;

            case SHOOTING2:
                // Follow path to shooter.
                if (!started) {
                    if (startingSideTipped) {
                        follower.follow(pathToUpperShoot);
                    } else {
                        follower.follow(pathToLowerShoot);
                    }

                    started = true;
                    stateTimer.reset();
                }
                // Raise servo
                if (flowerCollection.state() != CollecterState.UP && follower.parametricCompletion() >= 0.25) {
                    intake.stop(telemetryMirror);
                    flowerCollection.up();
                }

                // Shoot
                if (follower.atParametricEnd()) {

                    // Same flow as the SHOOTING state: fire once (passageOpened guards
                    // re-fire), keep feeding until the window elapses, then park.
                    // doneShooting is only a marker that fire() has been commanded -
                    // gating the timer transition on it parks before feeding (the old
                    // else-branch bug) and never parking at all once removed.
                    shooter.run(null, telemetryMirror);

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
                        doneShooting = true;
                    }

                    intake.loadBallToShooter(telemetryMirror);
                    if (stateTimer.seconds() >= INTAKE_RUN_SECONDS) {
                        intake.stop(telemetryMirror);
                        shooter.reset(telemetryMirror);
                        state = State.PARKING;
                    }
                }
                // Go to Parking
                break;

            case PARKING:
                if (!pathToParkStarted) {
                    follower.follow(pathToPark.get());
                    pathToParkStarted = true;
                } else if (!follower.isBusy()) {
                    follower.hold(follower.pose());
                    state = FlowerCollectionAutonomous.State.FINISHED;
                }
                break;

            case FINISHED:
                stop();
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

    public class LazySupplier<T> {
        private Supplier<T> supplier;
        private T value;
        private boolean initialized = false;

        public LazySupplier(Supplier<T> supplier) {
            this.supplier = supplier;
        }

        public T get() {
            if (!initialized) {
                value = supplier.get();
                initialized = true;
            }
            return value;
        }
    }
}
