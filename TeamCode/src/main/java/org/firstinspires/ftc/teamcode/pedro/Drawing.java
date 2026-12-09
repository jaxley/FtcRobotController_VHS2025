package org.firstinspires.ftc.teamcode.pedro;

import com.bylazar.field.FieldManager;
import com.bylazar.field.PanelsField;
import com.bylazar.field.Style;
import com.pedropathing.follower.Follower;
import com.pedropathing.math.Pose;
import com.pedropathing.math.Vector2D;
import com.pedropathing.paths.Path;

import java.util.ArrayList;
import java.util.List;

/**
 * This is the Drawing class. It handles the drawing of stuff on Panels Dashboard, like the robot.
 *
 * Ported from the 2025-code-compile-fix branch (Pedro Pathing 2.0.4) to Pedro Pathing 3 /
 * Panels field 0.3.2. PP3's Follower does not expose a pose history, so the actual driven
 * path is recorded here instead; paths are drawn by sampling the path instead of
 * getPanelsDrawingPoints().
 *
 * Two colors: blue is the planned route (every path followed this run plus the follower's
 * closest point on the current one), green is where the robot actually went (the recorded
 * trail plus the robot marker). The Panels canvas clears after every packet, so everything
 * is redrawn each loop from the histories below - that is what makes the overlays persist
 * on the field for the whole OpMode run.
 */
public class Drawing {
    public static final double ROBOT_RADIUS = 9; // woah
    public static final int PATH_SAMPLES = 100;

    /** Minimum distance, in inches, between recorded trail points. */
    public static final double TRAIL_MIN_DISTANCE = 2;
    /** Trail cap so long teleop runs stay bounded; oldest points are dropped first. */
    public static final int MAX_TRAIL_POINTS = 1000;
    /** Cap on distinct planned paths remembered per run. */
    public static final int MAX_PLANNED_PATHS = 16;

    private static final FieldManager panelsField = PanelsField.INSTANCE.getField();

    /** Blue: the planned route and the closest point on the current path. */
    private static final Style plannedLook = new Style(
            "", "#3F51B5", 0.75
    );
    /** Green: the actual driven trail and the robot marker. */
    private static final Style actualLook = new Style(
            "", "#4CAF50", 0.75
    );

    /** Poses the robot has actually visited this run, decimated by TRAIL_MIN_DISTANCE. */
    private static final List<Pose> trail = new ArrayList<>();
    /** Paths followed this run, deduplicated, so the planned route persists after completion. */
    private static final List<Path> plannedPaths = new ArrayList<>();

    /**
     * This prepares Panels Field for using Pedro Offsets and clears the run histories
     * so each OpMode run starts with a fresh field.
     */
    public static void init() {
        panelsField.setOffsets(PanelsField.INSTANCE.getPresets().getPEDRO_PATHING());
        trail.clear();
        plannedPaths.clear();
    }

    /**
     * This draws everything used for debugging the follower: every path followed so far
     * this run and the robot's closest point on the current one in blue (the planned
     * route), and the actual driven trail plus the robot itself in green.
     *
     * @param follower Pedro Follower instance.
     */
    public static void drawDebug(Follower follower) {
        Path currentPath = follower.currentPath();
        if (currentPath != null && !plannedPaths.contains(currentPath)) {
            if (plannedPaths.size() >= MAX_PLANNED_PATHS) {
                plannedPaths.remove(0);
            }
            plannedPaths.add(currentPath);
        }
        for (Path path : plannedPaths) {
            drawPath(path, plannedLook);
        }
        if (currentPath != null) {
            Pose closestPoint = follower.closestPose();
            if (closestPoint != null) {
                drawRobot(new Pose(closestPoint.x(), closestPoint.y(), currentPath.heading(follower.completion())), plannedLook);
            }
        }

        recordTrail(follower.pose());
        drawTrail(actualLook);
        drawRobot(follower.pose(), actualLook);

        sendPacket();
    }

    /**
     * This draws a robot at a specified Pose with a specified
     * look. The heading is represented as a line.
     *
     * @param pose  the Pose to draw the robot at
     * @param style the parameters used to draw the robot with
     */
    public static void drawRobot(Pose pose, Style style) {
        if (pose == null || Double.isNaN(pose.x()) || Double.isNaN(pose.y()) || Double.isNaN(pose.heading())) {
            return;
        }

        panelsField.setStyle(style);
        panelsField.moveCursor(pose.x(), pose.y());
        panelsField.circle(ROBOT_RADIUS);

        Vector2D v = Vector2D.unit(pose.heading()).times(ROBOT_RADIUS);
        double x1 = pose.x() + v.x() / 2, y1 = pose.y() + v.y() / 2;
        double x2 = pose.x() + v.x(), y2 = pose.y() + v.y();

        panelsField.setStyle(style);
        panelsField.moveCursor(x1, y1);
        panelsField.line(x2, y2);
    }

    /**
     * This draws a robot at a specified Pose. The heading is represented as a line.
     *
     * @param pose the Pose to draw the robot at
     */
    public static void drawRobot(Pose pose) {
        drawRobot(pose, actualLook);
    }

    /**
     * This draws the recorded actual driven trail with a specified look.
     *
     * @param style the parameters used to draw the trail with
     */
    public static void drawTrail(Style style) {
        if (trail.size() < 2) {
            return;
        }
        Pose first = trail.get(0);
        panelsField.setStyle(style);
        panelsField.moveCursor(first.x(), first.y());
        for (int i = 1; i < trail.size(); i++) {
            Pose p = trail.get(i);
            panelsField.line(p.x(), p.y());
            panelsField.moveCursor(p.x(), p.y());
        }
    }

    /**
     * Records the given pose onto the actual driven trail once the robot has moved
     * at least TRAIL_MIN_DISTANCE from the last recorded point. PP3's Pose is
     * immutable, so the instances can be stored as-is.
     */
    private static void recordTrail(Pose pose) {
        if (pose == null || Double.isNaN(pose.x()) || Double.isNaN(pose.y())) {
            return;
        }
        if (!trail.isEmpty()) {
            Pose last = trail.get(trail.size() - 1);
            if (Math.hypot(pose.x() - last.x(), pose.y() - last.y()) < TRAIL_MIN_DISTANCE) {
                return;
            }
        }
        if (trail.size() >= MAX_TRAIL_POINTS) {
            trail.remove(0);
        }
        trail.add(pose);
    }

    /**
     * This draws a Path with a specified look by sampling it.
     *
     * @param path  the Path to draw
     * @param style the parameters used to draw the Path with
     */
    public static void drawPath(Path path, Style style) {
        Pose first = path.get(0);
        panelsField.setStyle(style);
        panelsField.moveCursor(first.x(), first.y());
        for (int i = 1; i <= PATH_SAMPLES; i++) {
            Pose p = path.get((double) i / PATH_SAMPLES);
            panelsField.line(p.x(), p.y());
            panelsField.moveCursor(p.x(), p.y());
        }
    }

    /**
     * This tries to send the current packet to FTControl Panels.
     */
    public static void sendPacket() {
        panelsField.update();
    }
}
