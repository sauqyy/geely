package com.ex2.cardata;

import java.io.*;
import java.nio.ByteBuffer;
import java.util.Arrays;

/** Runs without Android: java -cp out com.ex2.cardata.Tests */
public final class Tests {
    static int count;

    static void eq(String what, Object want, Object got) {
        count++;
        boolean same = want instanceof Double && got instanceof Double ? Math.abs((Double) want - (Double) got) < 1e-6
                : java.util.Objects.equals(want, got);
        if (!same) throw new AssertionError(what + ": wanted " + want + ", got " + got);
    }

    public static void main(String[] a) throws Exception {
        release(); vhal(); can(); energy(); estimate(.1); estimate(1); log(); car(); csv(); protocol(false); protocol(true);
        System.out.println(count + " checks passed");
    }

    static void log() {
        EnergyLog e = new EnergyLog();
        eq("too short", false, e.update(.02, .2));
        eq("250 m", true, e.update(.05, .25));
        eq("kWh/100 km", 20.0, (double) e.get(0, 1));
        e.update(.05, .5);
        eq("average", 10.0, (double) e.average(2));
        eq("after a reset", false, e.update(0, 0));
        eq("after a reset", true, e.update(.025, .25));
        eq("counts from the reset", 10.0, (double) e.get(0, 1));
        EnergyLog f = new EnergyLog();
        f.load(e.save());
        eq("saved", 3, f.size());
        eq("saved order", 20.0, (double) f.get(0, 3));
        f.load("1 x");
        eq("damaged", 0, f.size());
        for (int i = 1; i < 200; i++) f.update(i * .05, i * .25);
        eq("full", EnergyLog.MAX, f.size());
    }

    /** 60 km/h and 15 kWh/100 km, with a battery % that shows steps of the given size. */
    static void estimate(double step) {
        CarState s = new CarState();
        EnergyLog e = new EnergyLog();
        s.set(Field.SPEED, 60.0);
        for (int i = 0; i <= 60 * 60 * 10; i++) { // an hour, ten times a second
            double used = i / 36000.0 * 60 * .15 / CarState.USABLE_KWH * 100;
            s.set(Field.SOC, Math.ceil((80 - used) / step) * step);
            s.tick(i * 100L);
            e.update(s.energyKwh(), s.distanceKm());
        }
        eq("estimated", true, s.estimated());
        eq("estimate with steps of " + step, true, Math.abs(s.energyKwh() / s.distanceKm() * 100 - 15) < .3 && s.distanceKm() > 52);
        eq("in the graph", true, e.size() == EnergyLog.MAX && Math.abs(e.average(e.size()) - 15) < .5);
        double before = s.energyKwh();
        s.set(Field.SPEED, 0.0);
        for (int i = 1; i < 300; i++) { s.set(Field.SOC, 59 + i * .1); s.tick(3600000L + i * 100); }
        eq("charging is not consumption", before, s.energyKwh());
    }

    static void release() throws Exception {
        String sha = new String(new char[64]).replace('\0', 'A');
        Release r = Release.parse("version=9\r\nname=9.0\nsha256=" + sha + "\n");
        eq("release", "9 9.0 " + sha.toLowerCase(), r.code + " " + r.name + " " + r.sha256);
        for (String bad : new String[]{"", "404: Not Found", "version=9\nname=9.0\nsha256=12", "version=x\nname=9.0\nsha256=" + sha, "version=9\nname=<b>\nsha256=" + sha}) {
            boolean refused = false;
            try { Release.parse(bad); } catch (IOException e) { refused = true; }
            eq("refused: " + bad, true, refused);
        }
    }

    static int at(int[] px, float[] p) { return px[(int) p[1] * 400 + (int) p[0]]; }

    static void car() {
        Camera c = new Camera(Math.PI, .3, 9, .7f, 0, 200, 150, 600);
        float[] p = new float[3];
        c.project(0, .7f, 0, p, 0);
        eq("centre", 200.0, (double) p[0]);
        c.project(1, .7f, 0, p, 0);
        eq("right is right from behind", true, p[0] > 210);
        int white = 0xF2F2EF, blue = 0x2040C0;
        int[] a = CarModel.render(c, 400, 300, 2, false, false, false, false, 0, 0, white, false, new float[CarModel.OPENINGS]), b = CarModel.render(c, 400, 300, 2, false, true, false, false, 1, 0, blue, true, new float[CarModel.OPENINGS]);
        eq("clear corner", 0, a[0]);
        eq("no red light yet", 0, count(a, 0xFFFF2A30, 0, 400));
        int[] near = CarModel.render(new Camera(Math.PI, .3, 9, .9f, 0, 200, 150, 1600), 400, 300, 2, false, true, true, false, 0, 0, blue, true, new float[CarModel.OPENINGS]);
        eq("both brake lights", true, count(near, 0xFFFF2A30, 0, 160) > 15 && count(near, 0xFFFF2A30, 240, 400) > 15);
        eq("both reverse lights", true, count(near, 0xFFFFFFFF, 0, 200) > 15 && count(near, 0xFFFFFFFF, 200, 400) > 15);
        eq("left signal", true, count(b, 0xFFFFB02E, 0, 200) > 5);
        eq("right signal off", 0, count(b, 0xFFFFB02E, 200, 400));
        Camera front = new Camera(0, .3, 9, .9f, 0, 200, 150, 1600);
        int[] off = CarModel.render(front, 400, 300, 2, false, false, false, false, 0, 0, blue, false, new float[CarModel.OPENINGS]);
        int[] left = CarModel.render(front, 400, 300, 2, false, false, false, true, 1, 0, blue, false, new float[CarModel.OPENINGS]);
        eq("front signal on the left only", true, count(off, 0xFFFFB02E, 0, 400) == 0 && count(left, 0xFFFFB02E, 200, 400) > 5 && count(left, 0xFFFFB02E, 0, 200) == 0);
        eq("headlights light up", true, count(left, 0xFFFFFFFF, 0, 200) > count(off, 0xFFFFFFFF, 0, 200) + 20);
        c.project(.1f, .75f, -2.06f, p, 0);
        int pw = at(a, p), pb = at(b, p);
        System.out.printf("white paint is %06X%n", pw & 0xFFFFFF);
        eq("white paint", true, (pw & 255) > 165 && (pw >> 16 & 255) - (pw & 255) < 12); // a little darker than the white screen, not tinted
        eq("blue paint", true, (pb & 255) > 2 * (pb >> 16 & 255));
        c.project(0, 1.57f, -.6f, p, 0);
        eq("black roof", true, (at(b, p) & 255) < 130 && (at(a, p) & 255) > 165);
        Paint3D x = new Paint3D(), y = new Paint3D();
        x.choice = Paint3D.OWN; x.blackRoof = true; x.own[0] = .333f; x.own[1] = 1; x.own[2] = 1;
        y.load(x.save());
        eq("paint saved", x.save(), y.save());
        eq("green", true, (y.color() >> 8 & 255) == 255 && (y.color() & 255) < 5 && y.color() < 0);
        y.load("99 1 0 0 0"); y.load("x");
        eq("damaged paint ignored", x.save(), y.save());
        eq("red", 0xFF0000, Paint3D.hsv(0, 1, 1));
        eq("grey", 0x808080, Paint3D.hsv(.4f, 0, .5f));
    }

    static int count(int[] px, int color, int from, int to) {
        int n = 0;
        for (int i = 0; i < px.length; i++) if (px[i] == color && i % 400 >= from && i % 400 < to) n++;
        return n;
    }

    static void vhal() {
        CarState s = new CarState();
        VhalDecoder d = new VhalDecoder(s);
        d.onValue(VhalDecoder.SPEED_RAW, 0, 673, 3);
        eq("raw speed", 673 * 0.05625, s.get(Field.SPEED));
        d.onValue(VhalDecoder.SPEED, 0, 37.8f, 0);
        d.onValue(VhalDecoder.SPEED_RAW, 0, 0, 3);
        eq("main speed wins", (double) 37.8f, s.get(Field.SPEED));
        d.onValue(VhalDecoder.STEERING, 0, -123.5f, 3);
        eq("steering, status 3 is good", -123.5, s.get(Field.STEERING));
        d.onValue(VhalDecoder.STEERING, 0, 0f, 1);
        eq("status 1 is no value", null, s.get(Field.STEERING));
        d.onValue(VhalDecoder.BRAKE, 0, 1, 0); eq("brake", 1.0, s.get(Field.BRAKE));
        d.onValue(VhalDecoder.OUTSIDE, 0, 140, 3); eq("outside", 30.0, s.get(Field.OUTSIDE));
        d.onValue(VhalDecoder.OUTSIDE, 0, 0, 3); eq("outside 0 is no value", null, s.get(Field.OUTSIDE));
        d.onValue(VhalDecoder.AUX12V, 0, 137, 3); eq("12 V", 13.7, s.get(Field.AUX12V));
        d.onValue(VhalDecoder.SOC, 0, 725, 0); eq("soc x10", 72.5, s.get(Field.SOC));
        d.onValue(VhalDecoder.SOC, 0, 72, 0); eq("soc", 72.0, s.get(Field.SOC));
        d.onValue(VhalDecoder.DRIVE_MODE, 0, 570491139, 0); eq("sport", 3.0, s.get(Field.DRIVE_MODE));
        d.onValue(VhalDecoder.DRIVE_MODE, 0, 0, 0); eq("unknown mode", null, s.get(Field.DRIVE_MODE));
        for (int area : VhalDecoder.DOOR_AREAS) d.onValue(VhalDecoder.DOORS, area, area == 4 ? 1 : 2, 0);
        eq("one door open", 1.0, s.get(Field.DOORS_OPEN));
        eq("which door", 2.0, s.get(Field.DOORS_MASK));
        d.onValue(VhalDecoder.DOORS, 0x20000000, 1, 3); eq("tailgate too", 34.0, s.get(Field.DOORS_MASK));
        d.onValue(VhalDecoder.TAILGATE, 0, 0, 3); eq("the main signal wins", 34.0, s.get(Field.DOORS_MASK));
        d.onValue(VhalDecoder.LOW_BEAM, 0, 1, 3); d.onValue(VhalDecoder.HIGH_BEAM, 0, 0, 3); eq("headlights", 1.0, s.get(Field.HEADLIGHTS));
        d.onValue(VhalDecoder.LOW_BEAM, 0, 0, 3); eq("headlights off", 0.0, s.get(Field.HEADLIGHTS));
        CarState t = new CarState();
        VhalDecoder alt = new VhalDecoder(t);
        alt.onValue(VhalDecoder.DOORS, 0x20000000, 0, 3); eq("0 is no answer", null, t.get(Field.DOORS_MASK));
        alt.onValue(VhalDecoder.TAILGATE, 0, 1, 3); alt.onValue(VhalDecoder.HOOD, 0, 1, 3); alt.onValue(VhalDecoder.DOORS_ALT, 0x10, 1, 3);
        eq("the maker's signals", 52.0, t.get(Field.DOORS_MASK));
        eq("gears", "PRND", VhalDecoder.gear(4.0) + VhalDecoder.gear(2.0) + VhalDecoder.gear(1.0) + VhalDecoder.gear(8.0));
        s.set(Field.SPEED, 0.0);
        VhalDecoder g = new VhalDecoder(s);
        g.onValue(VhalDecoder.PARKED, 0, 1, 3); eq("only the parking signal", 4.0, s.get(Field.GEAR));
        g.onValue(VhalDecoder.GEAR_MAKER, 0, 4, 3); eq("the maker's gear", 8.0, s.get(Field.GEAR));
        g.onValue(VhalDecoder.GEAR_LEVER, 0, 0, 0); eq("0 is no gear", 8.0, s.get(Field.GEAR));
        g.onValue(VhalDecoder.GEAR, 0, 2, 1); eq("gear counts with any status", 2.0, s.get(Field.GEAR));
        g.onValue(VhalDecoder.SOC_ALT, 0, 66.9f, 0); eq("other battery %", (double) 66.9f, s.get(Field.SOC));
        g.onValue(VhalDecoder.SOC, 0, 70, 0); g.onValue(VhalDecoder.SOC_ALT, 0, 60f, 0); eq("main battery % wins", 70.0, s.get(Field.SOC));
        g.onValue(VhalDecoder.AVERAGE, 0, 345, 3); eq("cluster average", 14.5, s.get(Field.AVERAGE));
        d.onValue(VhalDecoder.GEAR, 0, "text", 0); eq("not a number", null, s.get(Field.GEAR));
    }

    static void can() {
        CarState s = new CarState();
        CanDecoder d = new CanDecoder(s);
        d.onSignal(CanDecoder.VOLT, 400, true);
        eq("no power without current", null, s.get(Field.POWER));
        d.onSignal(CanDecoder.AMP, 99.8, true); eq("driving", 40.0, s.get(Field.POWER));
        d.onSignal(CanDecoder.AMP, -50.2, true); eq("regen", -20.0, s.get(Field.POWER));
        d.onSignal(CanDecoder.AMP, -500.2, true); eq("raw 0 is no value", null, s.get(Field.POWER));
    }

    static void energy() {
        CarState s = new CarState();
        s.set(Field.POWER, 36.0); s.set(Field.SPEED, 72.0);
        for (int t = 0; t <= 100000; t += 100) s.tick(t);
        eq("1 kWh", 1.0, s.energyKwh()); eq("2 km", 2.0, s.distanceKm());
        s.tick(900000); eq("gaps are not counted", 1.0, s.energyKwh());
    }

    static void csv() {
        CarState s = new CarState();
        s.set(Field.SPEED, 50.0); s.set(Field.STEERING, -1.25); s.set(Field.GEAR, 8.0);
        String row = Csv.row(5, s);
        eq("same columns", Csv.header().split(",", -1).length, row.split(",", -1).length);
        eq("row start", true, row.startsWith("5,50,-1.250,,"));
        eq("gear letter", true, row.contains(",D,"));
    }

    /** A small fake reader: two schema pages, one frame, live update, then a heartbeat that says "source lost". */
    static void protocol(boolean malformed) throws Exception {
        PipedInputStream clientIn = new PipedInputStream(65536), serverIn = new PipedInputStream(65536);
        PipedOutputStream serverOut = new PipedOutputStream(clientIn), clientOut = new PipedOutputStream(serverIn);
        Thread server = new Thread(() -> {
            try {
                DataInputStream in = new DataInputStream(serverIn);
                while (true) {
                    byte[] h = new byte[32];
                    in.readFully(h);
                    ByteBuffer hb = ByteBuffer.wrap(h);
                    byte[] body = new byte[hb.getInt(12)];
                    in.readFully(body);
                    int type = hb.getShort(6);
                    if (type == RoadcastClient.HELLO) reply(serverOut, 2, ByteBuffer.allocate(36).putInt(10).putInt(1).putInt(2).array());
                    if (type == RoadcastClient.GET_SCHEMA) {
                        int i = ByteBuffer.wrap(body).getInt();
                        byte[] name = (i == 0 ? "Something_Else" : CanDecoder.VOLT).getBytes("UTF-8");
                        ByteBuffer b = ByteBuffer.allocate(24 + 44 + name.length + 1);
                        b.putInt(1).putInt(2).putInt(i).putInt(1).putLong(7);
                        b.putInt(24 + 8, i).putShort(24 + 22, (short) (malformed ? 60000 : name.length)).putShort(24 + 24, (short) 1);
                        b.position(24 + 44); b.put(name).put((byte) 'V');
                        reply(serverOut, 13, b.array());
                    }
                    if (type == RoadcastClient.GET_FRAMES) reply(serverOut, 4, ByteBuffer.allocate(20).putLong(1).putInt(1).putInt(0).putShort((short) 1).array());
                    if (type == RoadcastClient.GET_SIGNALS) { reply(serverOut, 7, heartbeat(1)); reply(serverOut, 15, batch(0, 2, 1, 398.5, 2)); }
                    if (type == RoadcastClient.SUBSCRIBE) {
                        reply(serverOut, 7, heartbeat(1));
                        reply(serverOut, 16, batch(-1, 1, 1, 401.0, 3));
                        reply(serverOut, 7, heartbeat(0));
                    }
                }
            } catch (IOException ignored) { }
        });
        server.setDaemon(true);
        server.start();
        StringBuilder seen = new StringBuilder();
        String end = "";
        try { new RoadcastClient(clientIn, clientOut, CanDecoder.VOLT).run((n, v, ok) -> seen.append(n).append(v).append(ok).append(';')); }
        catch (IOException e) { end = e.getMessage(); }
        if (malformed) { eq("malformed is an IOException", "malformed message", end); return; }
        eq("values", "BMSH_BattVolt398.5true;BMSH_BattVolt401.0false;", seen.toString());
        eq("end", "CAN source unavailable", end);
    }

    static byte[] heartbeat(int source) { byte[] b = new byte[40]; b[36] = (byte) source; return b; }

    static byte[] batch(int start, int n, int index, double value, int state) {
        ByteBuffer b = ByteBuffer.allocate(20 + 40 * n);
        b.putLong(1).putInt(2).putInt(start).putShort((short) n);
        int p = 20 + 40 * (n - 1);
        b.putInt(p, index).put(p + 4, (byte) state).putDouble(p + 16, value);
        return b.array();
    }

    static void reply(OutputStream o, int type, byte[] body) throws IOException {
        ByteBuffer b = ByteBuffer.allocate(32 + body.length);
        b.putInt(RoadcastClient.MAGIC).putShort((short) 3).putShort((short) type).putInt(0).putInt(body.length).putLong(0).putLong(0).put(body);
        o.write(b.array());
        o.flush();
    }
}
