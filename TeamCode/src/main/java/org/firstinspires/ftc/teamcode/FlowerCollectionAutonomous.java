package org.firstinspires.ftc.teamcode;

import static com.pedropathing.api.Paths.curve;
import static com.pedropathing.api.Paths.line;
import static com.pedropathing.api.Paths.path;

import com.pedropathing.api.Paths;
import com.pedropathing.math.Pose;
import com.pedropathing.paths.Path;
import com.qualcomm.robotcore.util.ElapsedTime;
import com.qualcomm.robotcore.util.RobotLog;

import org.firstinspires.ftc.teamcode.pedro.Constants;
import org.firstinspires.ftc.teamcode.robot.CollecterState;
import org.firstinspires.ftc.teamcode.robot.FlowerCollection;
import org.firstinspires.ftc.teamcode.robot.Intake;
import org.firstinspires.ftc.teamcode.robot.Limelight;
import org.firstinspires.ftc.teamcode.robot.Poses;
import org.firstinspires.ftc.teamcode.robot.RobotBaseAutonomous;
import org.firstinspires.ftc.teamcode.robot.Shooter;
import org.firstinspires.ftc.teamcode.utils.TelemetryMirror;

import java.util.Optional;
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
    private Path flowerShake;
    private Path pathToLowerShoot;
    private Path pathToUpperShoot;
    boolean running = false;

    private static final double FLYWHEEL_TARGET_RPM = 3750;
    private static final double INTAKE_RUN_SECONDS = 3.0; // Not Calibrated
    private static final double SHOOT_ARRIVAL_INCHES = 3.0;
    private static final double PATH_TIMEOUT_SECONDS = 10.0;
    private boolean intakeStarted;
    private boolean doneShooting;

    private enum State { INITIALIZING, SHOOTING, FLOWER, SHOOTING2, PARKING, FINISHED }
    private FlowerCollectionAutonomous.State state = FlowerCollectionAutonomous.State.SHOOTING;

    private final ElapsedTime stateTimer = new ElapsedTime();
    private boolean flywheelStarted = false;
    private boolean passageOpened = false;
    private boolean pathToParkStarted = false;
    private boolean collectDown = false;
    private boolean started = false;
    private Optional<Boolean> startingSideUntipped = Optional.empty();

    protected FlowerCollectionAutonomous() {
        // Required for reflection
    }

    public FlowerCollectionAutonomous(Poses.Alliance alliance) {
        this.alliance = alliance;
    }

    Pose checkLimelightPose() {
        Pose limelightPose = limelight.getPositionFromTags();
        // separate limelight results into x, y, and heading
        double lx = limelightPose.x();
        double ly = limelightPose.y();
        double lHeading = limelightPose.heading();

        Pose autoStartPose = poses.get(Poses.NamedPose.LOWER_WALL_START);
        // separate starting pose into x, y, and heading
        double sx = autoStartPose.x();
        double sy = autoStartPose.y();
        double sHeading = autoStartPose.heading();

        // if limelight results are off by 10 in any value,
        // discard limelight results and default to using the starting pose
        boolean rejected = Math.abs(sx - lx) >= 10 || Math.abs(sy - ly) >= 10 || Math.abs(Math.toDegrees(sHeading) - Math.toDegrees(lHeading)) >= 10;
        telemetryMirror.addData("Limelight raw pose", limelightPose);
        telemetryMirror.addData("Limelight pose used", rejected ? "start pose (rejected)" : "limelight pose (accepted)");
        RobotLog.ii("FlowerAuto", "checkLimelightPose: limelight=(%.2f, %.2f, %.1f deg) start=(%.2f, %.2f, %.1f deg) -> %s",
                lx, ly, Math.toDegrees(lHeading), sx, sy, Math.toDegrees(sHeading),
                rejected ? "start pose" : "limelight pose");
        if (rejected) {
            return autoStartPose;
        } else {
            return limelightPose;
        }
    }

    @Override
    public void init() {
        poses = new Poses(alliance);
        follower = Constants.create(hardwareMap);

        telemetryMirror = new TelemetryMirror(telemetry, USE_PANELS);

        robotBase = RobotBaseAutonomous.getInstance(hardwareMap, telemetryMirror);
        telemetryMirror.addData("RobotId", RobotBaseAutonomous.robotId(hardwareMap));
        shooter = robotBase.getShooter().withAutonomousMode(telemetryMirror);
        intake = robotBase.getIntake();
        limelight = robotBase.getLimelight();
        flowerCollection = robotBase.getFlowerCollection();

        // Correctly sets up localizer starting position
        follower.setPose(checkLimelightPose());
        follower.update();

        // Set interpolation using .constant() inside the path instantiation
        pathToFlower = path(
                curve(poses.get(Poses.NamedPose.SHOOTING_LOWER_1), poses.get(Poses.NamedPose.LOWSHOOT_LOWFLWER_CTRL), poses.get(Poses.NamedPose.LOWER_FLOWER))
        ).linear(poses.get(Poses.NamedPose.SHOOTING_LOWER_1), poses.get(Poses.NamedPose.LOWER_FLOWER));
        flowerShake = path(
                line(poses.get(Poses.NamedPose.LOWER_FLOWER), poses.get(Poses.NamedPose.LOWER_FLOWER_REV)),
                line(poses.get(Poses.NamedPose.LOWER_FLOWER_REV), poses.get(Poses.NamedPose.LOWER_FLOWER))
        ).constant(poses.get(Poses.NamedPose.LOWER_FLOWER));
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
            case INITIALIZING:
                if (follower.pose() != poses.get(Poses.NamedPose.LOWER_WALL_START)) {
                    follower.follow(path(
                            line(follower.pose(), poses.get(Poses.NamedPose.LOWER_WALL_START)
                            ).linear(follower.pose(), poses.get(Poses.NamedPose.LOWER_WALL_START))
                    ));
                } else {
                    state = State.SHOOTING;
                }
                break;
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
                    startingSideUntipped = limelight.isLookingAtUntiltedGoal();
                    int apriltagsSpotted = limelight.numApriltagsSpotted();
                    telemetryMirror.addData("AprilTags spotted", apriltagsSpotted);
                    telemetryMirror.addData("Goal untipped", startingSideUntipped.map(Object::toString).orElse("unknown"));
                    RobotLog.ii("FlowerAuto", "Tip check: apriltags=%d untipped=%s",
                            apriltagsSpotted,
                            startingSideUntipped.map(Object::toString).orElse("unknown"));
                    state = State.FLOWER;
                    flywheelStarted = false;
                    passageOpened = false;
                }
                break;

            case FLOWER:
                // Follow path to flower.
                if (!started) {
                    follower.follow(pathToFlower);
                    stateTimer.reset();
                    started = true;
                }

                // Lower servo (maybe before reaching flower)
                if (flowerCollection.state() != CollecterState.DOWN && follower.parametricCompletion() >= 0.25) {
                    flowerCollection.down();
                }

                // Wait for the path to finish (or stall) before timing the intake
                // window, so SHOOTING2 always starts from a settled pose at the flower.
                if (!follower.atParametricEnd() && stateTimer.seconds() < PATH_TIMEOUT_SECONDS) {
                    break;
                }
                // Hold where we are instead of pressing into the flower while collecting.
                follower.hold(follower.pose());

                // Intake
                if (!intakeStarted) {
                    intake.loadBallToShooter(telemetryMirror);
                    stateTimer.reset();
                    intakeStarted = true;
                } else if (stateTimer.seconds() >= INTAKE_RUN_SECONDS * 2) {
                    if (startingSideUntipped.isPresent()) {
                        state = State.SHOOTING2;
                    } else {
                        state = State.SHOOTING2; // TODO: switch back to parking after 1st match and debug the limelight.numAprilTagsSpotted() function
                    }
                    started = false;
                }
                // Go to Shooting2
                break;

            case SHOOTING2:
                // Follow path to shooter.
                if (!started) {
                    if (startingSideUntipped.isPresent() && startingSideUntipped.get()) {
                        follower.follow(pathToLowerShoot);
                    } else {
                        follower.follow(pathToLowerShoot); // TODO: see todo on line 216
                    }

                    started = true;
                    stateTimer.reset();
                }
                // Raise servo
                if (flowerCollection.state() != CollecterState.UP && follower.parametricCompletion() >= 0.25) {
                    intake.stop(telemetryMirror);
                    flowerCollection.up();
                }

                // Shoot only once the robot has actually reached the shooting pose.
                // !isBusy() is not arrival: Pedro clears it on the path timeout or while
                // sitting still on the path start (the flower), which fired the shooter
                // from the flower. atParametricEnd() plus a proximity check is arrival.
                Pose shootTarget = poses.get(Poses.NamedPose.SHOOTING_LOWER_1);
                boolean atShootPose = Math.hypot(
                        follower.pose().x() - shootTarget.x(),
                        follower.pose().y() - shootTarget.y()) < SHOOT_ARRIVAL_INCHES;
                if (follower.atParametricEnd() && atShootPose) {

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
                } else if (stateTimer.seconds() >= PATH_TIMEOUT_SECONDS) {
                    // Path stalled or never reached the shooting pose: park instead of
                    // firing from wherever the robot gave up.
                    intake.stop(telemetryMirror);
                    shooter.reset(telemetryMirror);
                    state = State.PARKING;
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
