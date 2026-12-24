package com.ex2.cardata;

/** Every value the app knows by name. The label is also the CSV column. */
public enum Field {
    SPEED("speed_kmh"),
    STEERING("steering_deg"),
    BRAKE("brake_pressed"),
    ACCEL("accelerator_pct"),
    ACCEL_RAW("accelerator_raw"),
    POWER("battery_kw"),
    MOTOR_POWER("motor_kw"),
    CLIMATE_POWER("climate_kw"),
    VOLTS("battery_v"),
    AMPS("battery_a"),
    SOC("soc_pct"),
    SOC_CAN("soc_can_pct"),
    RANGE("range_km"),
    ODOMETER("odometer_km"),
    GEAR("gear"),
    OUTSIDE("outside_c"),
    AUX12V("aux_12v"),
    DRIVE_MODE("drive_mode"),
    REGEN("regen_level"),
    TURN("turn_signal"),
    DOORS_OPEN("doors_open"),
    IGNITION("ignition"),
    /** Which doors are open: 1 front left, 2 front right, 4 rear left, 8 rear right, 16 front trunk, 32 tailgate, added up. */
    DOORS_MASK("doors_mask"),
    HEADLIGHTS("headlights"),
    AVERAGE("cluster_kwh_per_100km");

    public final String label;
    Field(String label) { this.label = label; }
}
