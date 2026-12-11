# How to Use the Limelight 3A Camera in Java

A hands-on, step-by-step guide. Follow it top to bottom and you'll have the camera
working in your own OpMode. (Examples use this team's classes where they exist, but the
steps are the same anywhere in the project.)

## What you need to know first

The Limelight 3A is a **smart camera**: it does its own image processing inside the
camera, so your Java code never touches pixels. You configure *what it looks for* on the
camera's own web page (the "pipeline"), and your code just asks "what do you see?"
several times a second and turns the answer into motor commands.

Three terms you'll see everywhere:

| Term | Meaning |
|---|---|
| **Pipeline** | The vision program the camera runs ("find red objects", "AprilTags", ...). Configured on the camera's web dashboard, **not in Java**. Pipelines are numbered 0-9. |
| **`tx`** | Horizontal angle to the target in degrees. Negative = target left of center, positive = right. |
| **`ty`** | Vertical angle to the target in degrees. Useful for distance estimation. |

Everything in Java comes from one SDK class: `com.qualcomm.hardware.limelightvision.Limelight3A`.

## Step 0: Configure the camera (outside Java)

1. On the Driver Hub, open the Limelight dashboard (the Limelight hosts its own web UI -
   tap it in the Manage screen or browse to the camera's IP).
2. Create/edit a pipeline so it reliably detects your target. Test it in the dashboard's
   live view until the target is highlighted consistently.
3. In the Robot Configuration on the phone, add the Limelight as a **"Limelight 3A"**
   device named `limelight`. The name in the config must match the name your code looks
   up (see next step).

If the camera never reports a valid target later, come back here - 90% of "it doesn't
work" is pipeline tuning (lighting, exposure, color range), not Java.

## Step 1: Get the camera from the HardwareMap

```java
import com.qualcomm.hardware.limelightvision.Limelight3A;

Limelight3A limelight = hardwareMap.get(Limelight3A.class, "limelight");
```

**Team rule:** only `RobotBase` may call `hardwareMap.get(...)`. In this repo the
line above lives in `Limelight`'s constructor (`robot/Limelight.java`), called from
`RobotBase`. If you add camera features, put them in that class - don't sprinkle
`hardwareMap.get` around your OpMode.

## Step 2: Start the camera before you use it

The camera must be started, or every result comes back invalid:

```java
limelight.setPollRateHz(100);  // how often the SDK refreshes results (100 Hz is plenty)
limelight.pipelineSwitch(0);   // which pipeline to run - 0 is our default
limelight.start();             // processing begins; takes a moment to warm up
```

Do this in `init()` (or lazily on first use - our `Limelight` class does it lazily).
Then in `loop()` you ask for results:

```java
LLResult result = limelight.getLatestResult();
```

**Always null- and validity-check before reading angles:**

```java
if (result != null && result.isValid()) {
    double tx = result.getTx();  // horizontal error in degrees
    // ... aim with it
} else {
    // no target visible right now
}
```

`isValid()` is false when the pipeline doesn't currently see a match. That's normal and
happens constantly - always have an else-branch.

## Step 3: Stop the camera when you're done

```java
limelight.stop();
```

Call it from your OpMode's `stop()`. A camera left running can make the *next* OpMode's
camera startup flaky, so don't skip this. (In this repo, `RobotBase.stop()` handles it
via `limelight.shutdownCamera()`.)

## Step 4: Do something with `tx` - aiming

The classic pattern is a **P controller**: turn with power proportional to the error.

```java
double KP = 0.035;          // turn power per degree of error
double TOLERANCE = 1.2;     // "close enough" in degrees
double MIN_POWER = 0.15;    // floor so the robot doesn't stall when almost aimed
double MAX_POWER = 0.45;    // cap so it never whips around

double tx = result.getTx();                       // degrees off center
if (Math.abs(tx) < TOLERANCE) {
    // aimed - stop turning
} else {
    double turn = tx * KP;                         // proportional
    if (turn > 0) turn = Math.max(turn, MIN_POWER);
    else          turn = Math.min(turn, -MIN_POWER);
    turn = Math.max(-MAX_POWER, Math.min(MAX_POWER, turn));
    drive.turn(turn);   // however you command turning
}
```

Reading it as English: "the farther off-center the target is, the harder I turn; when
I'm within 1.2 degrees I'm done; never turn weaker than 0.15 (friction) or stronger
than 0.45 (safety)."

Tuning:
- **Overshoots / oscillates** → lower `KP`.
- **Aims too slowly** → raise `KP` or `MAX_POWER`.
- **Stalls just before locking on** → raise `MIN_POWER`.

## Using it in this project (the short version)

You almost never write the code above from scratch here - `robot/Limelight.java`
already implements it and `RobotBase` wires it in. To use it in an OpMode:

```java
RobotBase robot = RobotBase.getInstance(hardwareMap);

@Override
public void loop() {
    robot.run(gamepad1, telemetryMirror);
}

@Override
public void stop() {
    RobotBase.reset();   // team rule: reset the singleton every stop
}
```

Hold **Y** on the driver gamepad: the robot takes over turning and aims at the target.
The aiming math is exactly the Step 4 pattern; the knobs (`KP_TURN`,
`MIN_TURN_POWER`, `TARGET_TOLERANCE_DEG`, `SEARCH_ROTATION_SPEED`) sit at the top of
`Limelight.java`.

Two implementation details to know before you modify that class:

- The camera's turn command is written into a **virtual `Gamepad`**
  (`getTrackingGamepad()`) which `RobotBase` feeds to the drive while targeting is
  active - the camera "becomes the driver" instead of setting motor power directly.
- `right_stick_x` is set to `-turnPower / PedroPathingMecanumDrive.TURN_MAX_SPEED`
  because Pedro scales stick input internally; this cancels the scaling. If aiming ever
  turns the wrong way after a drive change, check that sign first.

## Other things you can read from a result

`LLResult` gives more than `tx` - useful when you outgrow basic aiming:

- `getTy()` - vertical angle (target height known → estimate distance).
- `getTa()` - target area % of the image (bigger = closer).
- `getPipelineIndex()` - which pipeline produced the result.

Switching pipelines at runtime (e.g. different target per game phase):

```java
limelight.pipelineSwitch(1);   // switch to pipeline 1; next results use it
```

## Troubleshooting checklist

1. **`isValid()` never true** → pipeline problem, not code. Open the dashboard, check
   the live view actually highlights the target under field lighting.
2. **`hardwareMap.get` throws** → device name in the Robot Configuration doesn't match
   `"limelight"` (or the camera isn't in the config at all).
3. **Results stale / laggy** → make sure you call `getLatestResult()` every loop and
   you started the camera with a reasonable `setPollRateHz`.
4. **Next OpMode can't start the camera** → previous OpMode didn't call `limelight.stop()`.
5. **Aims the wrong direction** → a sign is flipped somewhere between `tx`,
   `right_stick_x`, and the drive's turn convention.
