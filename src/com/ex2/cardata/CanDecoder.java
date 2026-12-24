package com.ex2.cardata;

/** Turns signals of the shared CAN reader into fields. */
public final class CanDecoder {
    public static final String VOLT = "BMSH_BattVolt", AMP = "BMSH_BattCurr", MOTOR = "VCU_DrvPwrAct",
            CLIMATE = "VCU_ThermalPwrAct", ACCEL = "VCU_AccelPedalPosition", SOC = "BMSH_BattSOC";
    public static final String[] WANTED = {VOLT, AMP, MOTOR, CLIMATE, ACCEL, SOC};
    public static final Field[] FIELDS = {Field.VOLTS, Field.AMPS, Field.POWER, Field.MOTOR_POWER,
            Field.CLIMATE_POWER, Field.ACCEL, Field.SOC_CAN};

    private final CarState state;
    private Double volts, amps;

    public CanDecoder(CarState state) { this.state = state; }

    public void onSignal(String name, double x, boolean valid) {
        switch (name) {
            case VOLT: volts = valid && x >= 100 && x <= 1000 ? x : null; state.set(Field.VOLTS, volts); power(); break;
            // Raw 0 decodes to -500.2 A and means "no value yet". The catalog reads a fixed 0.2 A low.
            case AMP: amps = valid && Math.abs(x) <= 500 ? x + 0.2 : null; state.set(Field.AMPS, amps); power(); break;
            case MOTOR: state.set(Field.MOTOR_POWER, valid && Math.abs(x) < 204 ? x : null); break;
            case CLIMATE: state.set(Field.CLIMATE_POWER, valid && x >= 0 && x < 20 ? x : null); break;
            case ACCEL: state.set(Field.ACCEL, valid && x >= 0 && x <= 102 ? Math.min(100, x) : null); break;
            case SOC: state.set(Field.SOC_CAN, valid && x > 0 && x <= 100 ? x : null); break;
            default: break;
        }
    }

    /** Positive: the battery is giving power. Negative: regeneration or charging. */
    private void power() { state.set(Field.POWER, volts == null || amps == null ? null : volts * amps / 1000); }
}
