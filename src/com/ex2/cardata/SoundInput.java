package com.ex2.cardata;

/** Decides what the synth should do from what the car says. */
public final class SoundInput {
    private final Pedal pedal = new Pedal();
    private boolean seenOn;

    public void update(CarState s, SoundSettings settings, Synth synth, boolean inCall, long nowMs) {
        Double speed = s.get(Field.SPEED), gear = s.get(Field.GEAR), ignition = s.get(Field.IGNITION);
        float throttle = pedal.read(s, nowMs);
        // Only trust "off" after seeing "on": projects disagree on what the other values mean.
        if (ignition != null && ignition == 4) seenOn = true;
        boolean off = seenOn && ignition != null && ignition != 4;
        boolean park = gear != null && gear == 4, neutral = gear != null && gear == 1;
        boolean audible = speed != null && !off && !inCall && !(park && settings.choice == SoundSettings.EV);
        synth.input(speed == null ? 0 : speed.floatValue(), throttle, !park && !neutral, audible);
        if (inCall) settings.rev = false;
    }
}
