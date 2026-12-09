package org.firstinspires.ftc.teamcode;

import com.pedropathing.paths.Path;
import com.qualcomm.robotcore.util.ElapsedTime;

import static com.pedropathing.api.Paths.*;

import org.firstinspires.ftc.teamcode.pedro.Constants;
import org.firstinspires.ftc.teamcode.robot.Intake;
import org.firstinspires.ftc.teamcode.robot.Poses;
import org.firstinspires.ftc.teamcode.robot.RobotBaseAutonomous;
import org.firstinspires.ftc.teamcode.robot.Shooter;
import org.firstinspires.ftc.teamcode.utils.TelemetryMirror;

public class ShootParkAuto extends PanelsOpMode {
    public static final boolean USE_PANELS = true;
    protected Poses.Alliance alliance;

    private Poses poses;
    private RobotBaseAutonomous robotBase;
    private Shooter shooter;
    private Intake intake;
    private Path pathToShoot;
    private Path pathToPark;

    private static final double FLYWHEEL_TARGET_RPM = 3650;
    private static final double INTAKE_RUN_SECONDS = 3.0; // Not Calibrated

    private enum State { START, SHOOTING, PARKING, FINISHED }
    private State state = State.START;

    private final ElapsedTime stateTimer = new ElapsedTime();
    private boolean flywheelStarted = false;
    private boolean passageOpened = false;
    private boolean pathToParkStarted = false;

    public ShootParkAuto(Poses.Alliance alliance) {
        this.alliance = alliance;
    }

    public void init() {
        poses = new Poses(alliance);
        follower = Constants.create(hardwareMap);

        follower.setPose(poses.get(Poses.NamedPose.UPPER_CORNER_START));
        follower.update();

        telemetryMirror = new TelemetryMirror(telemetry, USE_PANELS);

        robotBase = RobotBaseAutonomous.getInstance(hardwareMap, telemetryMirror);
        shooter = robotBase.getShooter().withAutonomousMode(telemetryMirror);
        intake = robotBase.getIntake();

        pathToShoot = path(
                line(poses.get(Poses.NamedPose.UPPER_CORNER_START), poses.get(Poses.NamedPose.SHOOTING_LOWER_1))
        ).linear(poses.get(Poses.NamedPose.UPPER_CORNER_START), poses.get(Poses.NamedPose.SHOOTING_LOWER_1));
        pathToPark = path(
                curve(poses.get(Poses.NamedPose.SHOOTING_LOWER_1), poses.get(Poses.NamedPose.LOWER_CONTROL_POINT), poses.get(Poses.NamedPose.PARK_LOWER))
        ).tangent();

        super.init();
    }

    @Override
    public void start() {
        telemetryMirror.setTelemetry(telemetry);
        stateTimer.reset();
    }

    @Override
    public void loop() {
        follower.update();
        telemetryMirror.update();

        switch (state) {
            case START:
                follower.follow(pathToShoot);
                state = State.SHOOTING;
                break;

            case SHOOTING:
                shooter.run(null, telemetryMirror); // initializes PIDF/encoder modes; auto mode never touches the gamepad
                if (follower.isBusy()) {
                    break;
                }
                follower.hold(follower.pose());

                if (!flywheelStarted) {
                    // Spool the flywheel BEFORE opening the passage: the preloaded ball
                    // must hit an already-spinning wheel, not one commanded this loop.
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
                    state = State.PARKING;
                }
                break;

            case PARKING:
                if (!pathToParkStarted) {
                    follower.follow(pathToPark);
                    pathToParkStarted = true;
                } else if (!follower.isBusy()) {
                    follower.hold(follower.pose());
                    state = State.FINISHED;
                }
                break;

            case FINISHED:
                shooter.stopFlywheel(telemetryMirror);
                intake.stop(telemetryMirror);
                break;
        }

        telemetryMirror.addData("Auto State", state);
        telemetryMirror.addData("position", follower.pose());
        telemetryMirror.addData("velocity", follower.velocity());
        telemetryMirror.addData("heading", follower.pose().heading());

        super.loop();
    }

    @Override
    public void stop() {
        if (robotBase != null) {
            shooter.stopFlywheel(telemetryMirror);
            intake.stop(telemetryMirror);
            robotBase.stop(telemetryMirror);
        }
        // Drive is Follower-owned in auto; zero it directly.
        stopDriveMotors();
        RobotBaseAutonomous.reset();
    }
}
