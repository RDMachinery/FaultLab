import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.*;
import java.io.*;
import java.nio.file.Files;
import java.util.*;
import java.util.List;
import java.util.stream.*;

/**
 * Fault Lab: little evolved networks of gates learn how a healthy machine behaves, then notice when it stops.
 *
 * Nobody shows them a fault. They watch the on/off signals of a bottling line, each learns to guess what one signal will
 * do next, and a watchman keeps a tally of how often they are surprised.
 *
 * Run it with:  java FaultLab.java      (Java 17 or later)
 * By Mario Gianota, with Claude.
 */
public class FaultLab {

    // =====================================================================  THE MACHINE

    enum Fault {
        NONE("Nothing wrong", "", ""),
        VALVE("Filling valve sticks", "It shuts two ticks late, every time.", "VALVE"),
        EYE("Dirty electric eye", "The eye at the filler loses sight of the bottle one tick in twelve.", "FILL EYE"),
        BELT("Belt slips", "One step in five goes nowhere.", "BELT"),
        NOZZLE("Nozzle half blocked", "Bottles take longer to fill.", "FULL"),
        PUMP("Tired pump", "The tank refills at about half speed.", "PUMP"),
        LEAK("Leaking tank", "The tank loses a little all the time.", "PUMP"),
        CAPS("Capper misses", "One cap in five goes missing, where it used to be one in twenty-five.", "CAP ON"),
        GATE("Reject gate jammed", "It never opens, so uncapped bottles go out of the door.", "GATE"),
        HEATER("Heater half burnt out", "It heats at about half strength.", "HEATER"),
        TIMING("Gate out of step", "It opens four ticks early, for the wrong bottle.", "GATE"),
        CROSSED("Crossed wires", "Someone has swapped the plugs of the first eye and the last.", "INFEED EYE");
        final String name, about, part; Fault(String n, String a, String p) { name = n; about = a; part = p; }
    }

    /** A small bottling line. The watcher sees only the fifteen on/off signals in "panel", never the tank, the bottles or the timers. */
    static final class Machine {
        static final String[] NAMES = {"INFEED EYE", "BELT", "FILL EYE", "VALVE", "FULL", "CAP EYE", "CAPPER", "CAP ON", "GATE", "OUT EYE", "TANK LOW", "PUMP", "TANK HIGH", "HEATER", "WARM"};
        static final int INFEED = 0, BELT = 1, FILLEYE = 2, VALVE = 3, FULL = 4, CAPEYE = 5, CAPPER = 6, CAPON = 7, GATE = 8, OUTEYE = 9, LOW = 10, PUMP = 11, HIGH = 12, HEATER = 13, WARM = 14;
        static final int FILLER = 12, CAPSTAND = 24, GATEPOST = 33, OUT = 40, END = 46;
        static final class Bottle { int at; double level; boolean cap, tried; double drop; }
        final SplittableRandom r; final List<Bottle> bottles = new ArrayList<>(); final boolean[] panel = new boolean[NAMES.length];
        double tank = 60, heat = 68; Fault fault = Fault.NONE; int gap = 8, good, bad, escaped;
        private boolean filling, wasFill, wasCap, pumping, heating = true; private int pressing, late, rejects;       // the controller's private memory
        Machine(long seed) { r = new SplittableRandom(seed); }
        private double wobble(double by) { return 1 + (r.nextDouble() - .5) * by; }
        private Bottle under(int place) { for (Bottle b : bottles) if (b.at >= place && b.at < place + 3) return b; return null; }

        void tick() {
            boolean[] p = panel;
            // ----- what the real world does
            if (p[BELT] && r.nextDouble() > (fault == Fault.BELT ? .20 : .01)) {
                for (Bottle b : bottles) b.at++;
                rejects >>>= 1;
                if (bottles.isEmpty() || bottles.get(bottles.size() - 1).at >= gap) { bottles.add(new Bottle()); gap = 7 + r.nextInt(8); }
                if (!bottles.isEmpty() && bottles.get(0).at >= END) { if (bottles.get(0).cap) good++; else escaped++; bottles.remove(0); }
            }
            Bottle f = under(FILLER), c = under(CAPSTAND), g = under(GATEPOST);
            if (p[VALVE] && tank > 0) { double q = (fault == Fault.NOZZLE ? .085 : .13) * wobble(.25); if (f != null) f.level += q; tank -= q * 5; }
            if (p[PUMP]) tank += (fault == Fault.PUMP ? .75 : 1.4) * wobble(.3); if (fault == Fault.LEAK) tank -= .12; tank = Math.max(0, tank);
            if (p[CAPPER] && c != null && !c.tried && pressing <= 2) { c.tried = true; c.cap = r.nextDouble() > (fault == Fault.CAPS ? .20 : .04); }
            if (p[GATE] && g != null && !g.cap) { bottles.remove(g); bad++; }
            heat += (p[HEATER] ? fault == Fault.HEATER ? .75 : 1.3 : 0) - .45 * wobble(.4);
            // ----- what the sensors say
            f = under(FILLER); c = under(CAPSTAND);
            p[INFEED] = under(2) != null; p[FILLEYE] = f != null && !(fault == Fault.EYE && r.nextInt(12) == 0); p[FULL] = f != null && f.level >= 1; p[CAPEYE] = c != null; p[CAPON] = c != null && c.cap; p[OUTEYE] = under(OUT) != null;
            p[LOW] = tank < 25; p[HIGH] = tank > 90; p[WARM] = heat > (p[WARM] ? 66 : 72);
            // ----- what the controller does about it
            if (p[FILLEYE] && !wasFill) filling = true; if (p[FULL] || !p[FILLEYE] && !wasFill) filling = false; wasFill = p[FILLEYE];
            if (p[CAPEYE] && !wasCap) pressing = 6; else if (pressing > 0 && --pressing == 0 && !p[CAPON]) rejects |= 0b1111 << (fault == Fault.TIMING ? 2 : 6); wasCap = p[CAPEYE];
            if (p[LOW]) pumping = true; if (p[HIGH]) pumping = false; heating = !p[WARM];
            late = filling ? fault == Fault.VALVE ? 2 : 0 : Math.max(0, late - 1);
            p[VALVE] = filling || late > 0; p[CAPPER] = pressing > 1; p[BELT] = !filling && pressing == 0; p[PUMP] = pumping; p[HEATER] = heating; p[GATE] = (rejects & 1) == 1 && fault != Fault.GATE;
        }
        int bits() { int b = 0; for (int i = 0; i < panel.length; i++) if (panel[fault != Fault.CROSSED ? i : i == INFEED ? OUTEYE : i == OUTEYE ? INFEED : i]) b |= 1 << i; return b; }
        static Log record(long seed, int ticks, Fault f) { Machine m = new Machine(seed); for (int i = 0; i < 500; i++) m.tick(); m.fault = f; int[] b = new int[ticks]; for (int i = 0; i < ticks; i++) { m.tick(); b[i] = m.bits(); } return new Log(NAMES, b); }
    }

    /** A recording: every signal at every tick. */
    static final class Log {
        final String[] names; final int[] rows; final int width, n;
        Log(String[] names, int[] rows) { this.names = names; this.rows = rows; width = names.length; n = rows.length; }
    }

    // =====================================================================  THE NETWORKS

    static final int RECENT = 16, GATES = 16, WARMUP = 300;
    static final int[] STEADY = {16, 32, 48, 64, 96, 128, 192, 256};                     // "has not changed for this long"
    static final int LAGS = RECENT + STEADY.length;                                       // everything a wire can ask about one signal

    /** Rolls one signal's past on by a tick: the last 16 values, then the "steady for this long" answers above them. */
    static long roll(long h, int[] run, int s, int bit) {
        run[s] = (h & 1) == bit ? run[s] + 1 : 1; long v = (h << 1 | bit) & (1L << RECENT) - 1;
        for (int i = 0; i < STEADY.length; i++) if (run[s] >= STEADY[i]) v |= 1L << RECENT + i; return v;
    }

    /** A recording turned on its side, so that one machine word holds 64 moments and a gate can answer all of them at once. */
    static final class Sheet {
        final int words, width; final long[][] past; final long[][] next; final long used;
        Sheet(Log g) {
            width = g.width; int n = (g.n - WARMUP - 1) / 64 * 64; words = n / 64; used = n; past = new long[width * LAGS][words]; next = new long[width][words];
            for (int s = 0; s < width; s++) { long h = 0; int[] run = new int[1];
                for (int t = 0; t < WARMUP + n; t++) { h = roll(h, run, 0, g.rows[t] >> s & 1); int i = t - WARMUP; if (i < 0) continue; long m = 1L << (i & 63); if ((g.rows[t + 1] >> s & 1) == 1) next[s][i >> 6] |= m; for (int k = 0; k < LAGS; k++) if ((h >> k & 1) == 1) past[s * LAGS + k][i >> 6] |= m; } }
        }
    }

    /**
     * A little network that watches one signal. Each gate has two wires, to signals (now, or up to 15 ticks ago) or to earlier
     * gates, and a rule: a four-line table saying what to do in each case. Two gates are the answer. Together with the signal
     * itself they sort every moment into one of eight kinds, and for each kind the healthy recording says how often a 1 came next.
     */
    static final class Net {
        final int inputs; final int[] a = new int[GATES], b = new int[GATES], rule = new int[GATES]; int one, two; double cost = 1e18, bits; int size; final double[] odds = new double[8]; final long[] count = new long[8];
        Net(int inputs) { this.inputs = inputs; }
        Net copy() { Net n = new Net(inputs); System.arraycopy(a, 0, n.a, 0, GATES); System.arraycopy(b, 0, n.b, 0, GATES); System.arraycopy(rule, 0, n.rule, 0, GATES); n.one = one; n.two = two; n.cost = cost; n.bits = bits; n.size = size; System.arraycopy(odds, 0, n.odds, 0, 8); System.arraycopy(count, 0, n.count, 0, 8); return n; }
        int active() { int m = 0; if (one >= inputs) m |= 1 << one - inputs; if (two >= inputs) m |= 1 << two - inputs; for (int i = GATES - 1; i >= 0; i--) if ((m >> i & 1) == 1) { if (a[i] >= inputs) m |= 1 << a[i] - inputs; if (b[i] >= inputs) m |= 1 << b[i] - inputs; } return m; }
        /** Which of the eight kinds of moment this is. "h" holds each signal's recent past, newest lowest. */
        int kind(long[] h, int signal) {
            int m = active(), v = 0;
            for (int i = 0; i < GATES; i++) if ((m >> i & 1) == 1) v |= (rule[i] >> (look(a[i], h, v) << 1 | look(b[i], h, v)) & 1) << i;
            return look(one, h, v) << 2 | look(two, h, v) << 1 | (int) (h[signal] & 1);
        }
        int look(int w, long[] h, int v) { return w >= inputs ? v >> w - inputs & 1 : (int) (h[w / LAGS] >> w % LAGS & 1); }
    }

    static final double LOG2 = Math.log(2);
    static double entropy(long k, long n) { if (n == 0) return 0; double p = (k + .4) / (n + .8); return -(k * Math.log(p) + (n - k) * Math.log(1 - p)) / LOG2; }

    /** One line of descent, for one signal. */
    static final class Line {
        final Sheet s; final int signal, inputs; final SplittableRandom r; final long[][] out; Net now, best; double heat; long lastGain; long births; final double wire;
        Line(Sheet s, int signal, long seed) { this.s = s; this.signal = signal; inputs = s.width * LAGS; r = new SplittableRandom(seed); out = new long[GATES][s.words]; wire = Math.log(inputs + GATES) / LOG2;
            again(null); }
        /** A fresh start, from nothing or from somebody else's network. */
        void again(Net from) { Net n = from; if (n == null) { n = new Net(inputs); for (int i = 0; i < GATES; i++) { n.a[i] = source(i); n.b[i] = source(i); n.rule[i] = r.nextInt(16); } n.one = inputs + r.nextInt(GATES); n.two = signal * LAGS; judge(n); } now = best = n; lastGain = births; }
        int source(int gate) { return gate > 0 && r.nextInt(2) == 0 ? inputs + r.nextInt(gate) : r.nextInt(s.width) * LAGS + (r.nextInt(5) == 0 ? RECENT + r.nextInt(STEADY.length) : Math.min(r.nextInt(RECENT), r.nextInt(RECENT))); }
        int nudge(int w, int gate) { if (w >= inputs || r.nextInt(2) == 0) return source(gate); int k = w % LAGS, g = w / LAGS; if (r.nextInt(3) == 0) g = r.nextInt(s.width); else k = Math.max(0, Math.min(LAGS - 1, k + (r.nextBoolean() ? 1 : -1))); return g * LAGS + k; }
        Net[] mates = new Net[0];
        /** A child with one answer from each parent, and whatever gates those answers need. Null if they will not all fit. */
        Net marry(Net x, Net y) {
            Net n = x.copy(); int[] used = {0}; int p = graft(n, x, r.nextBoolean() ? x.one : x.two, used, new HashMap<>()), q = p < 0 ? -1 : graft(n, y, r.nextBoolean() ? y.one : y.two, used, new HashMap<>());
            if (q < 0) return null; n.one = p; n.two = q; return n;
        }
        private int graft(Net to, Net from, int w, int[] used, Map<Integer, Integer> done) {
            if (w < inputs) return w; Integer d = done.get(w); if (d != null) return d; int g = w - inputs, a = graft(to, from, from.a[g], used, done), b = a < 0 ? -1 : graft(to, from, from.b[g], used, done); if (b < 0 || used[0] == GATES) return -1;
            int i = used[0]++; to.a[i] = a; to.b[i] = b; to.rule[i] = from.rule[g]; done.put(w, inputs + i); return inputs + i;
        }
        void step(int children) {
            Net keep = null;
            for (int c = 0; c < children; c++) { Net n = mates.length > 0 && r.nextInt(40) == 0 ? marry(now, mates[r.nextInt(mates.length)]) : null; boolean wed = n != null; if (!wed) n = now.copy();
                int m = n.active(); boolean same = !wed;                       // a change to a gate that nobody listens to cannot change the score
                if (!wed || r.nextBoolean()) do { int i = r.nextInt(GATES), what = r.nextInt(8); if (what > 5 || (m >> i & 1) == 1) same = false; switch (what) { case 0, 1 -> n.a[i] = nudge(n.a[i], i); case 2, 3 -> n.b[i] = nudge(n.b[i], i); case 4, 5 -> n.rule[i] ^= 1 << r.nextInt(4); case 6 -> n.one = nudge(n.one, GATES); default -> n.two = nudge(n.two, GATES); } } while (r.nextInt(4) != 0);
                if (!same) judge(n); births++; if (keep == null || n.cost <= keep.cost) keep = n; }
            // Ties go to the newcomer, so the unused gates can drift. A line with some heat in it will also take a small step backwards.
            if (keep.cost <= now.cost - heat * Math.log(r.nextDouble() + 1e-12)) now = keep;
            if (now.cost < best.cost - .5) lastGain = births; if (now.cost < best.cost) best = now;
        }
        long[] at(int w) { return w >= inputs ? out[w - inputs] : s.past[w]; }
        /** Counts the eight kinds of moment, and the ones that came next, by adding and taking away overlaps. */
        static void tally(long[] A, long[] B, long[] C, long[] T, long[] c, long[] k) {
            int x = 0, y = 0, z = 0, xy = 0, xz = 0, yz = 0, xyz = 0; for (int w = 0; w < T.length; w++) { long a = A[w], b = B[w], d = C[w]; x += Long.bitCount(a); y += Long.bitCount(b); z += Long.bitCount(d); xy += Long.bitCount(a & b); xz += Long.bitCount(a & d); yz += Long.bitCount(b & d); xyz += Long.bitCount(a & b & d); }
            spread(c, T.length * 64, x, y, z, xy, xz, yz, xyz); int n = 0; x = y = z = xy = xz = yz = xyz = 0;
            for (int w = 0; w < T.length; w++) { long t = T[w], a = A[w] & t, b = B[w] & t, d = C[w] & t; n += Long.bitCount(t); x += Long.bitCount(a); y += Long.bitCount(b); z += Long.bitCount(d); xy += Long.bitCount(a & b); xz += Long.bitCount(a & d); yz += Long.bitCount(b & d); xyz += Long.bitCount(a & b & d); }
            spread(k, n, x, y, z, xy, xz, yz, xyz);
        }
        private static void spread(long[] o, int n, int x, int y, int z, int xy, int xz, int yz, int xyz) { o[7] = xyz; o[6] = xy - xyz; o[5] = xz - xyz; o[3] = yz - xyz; o[4] = x - xy - xz + xyz; o[2] = y - xy - yz + xyz; o[1] = z - xz - yz + xyz; o[0] = n - x - y - z + xy + xz + yz - xyz; }
        void judge(Net n) {
            int m = n.active(); n.size = Integer.bitCount(m);
            for (int i = 0; i < GATES; i++) if ((m >> i & 1) == 1) { long[] x = at(n.a[i]), y = at(n.b[i]), o = out[i]; int q = n.rule[i]; long q0 = -(q & 1L), q1 = -(q >> 1 & 1L), q2 = -(q >> 2 & 1L), q3 = -(q >> 3 & 1L); for (int w = 0; w < o.length; w++) { long p = x[w], z = y[w]; o[w] = ~p & (~z & q0 | z & q1) | p & (~z & q2 | z & q3); } }
            long[] A = at(n.one), B = at(n.two), C = s.past[signal * LAGS], T = s.next[signal]; long[] k = new long[8], c = new long[8];
            tally(A, B, C, T, c, k);
            double bits = 0; for (int e = 0; e < 8; e++) { bits += entropy(k[e], c[e]) + (c[e] > 0 ? 6 : 0); n.odds[e] = (k[e] + .4) / (c[e] + .8); n.count[e] = c[e]; }
            n.bits = bits; n.cost = bits + n.size * (2 * wire + 4) + 2 * wire;
        }
    }

    /** All the networks, one for each signal, learning side by side. */
    static final class School {
        static final int LINES = 6, PATIENCE_BIRTHS = 10_000; static final double[] HEAT = {0, 1, 3, 6, 12, 25}; final Log log; final Sheet sheet; final Line[][] lines; final Net[] best; long rounds;
        School(Log g, long seed) { log = g; sheet = new Sheet(g); lines = new Line[g.width][LINES]; best = new Net[g.width]; IntStream.range(0, g.width * LINES).parallel().forEach(i -> { Line l = new Line(sheet, i / LINES, seed * 1000 + i); l.heat = HEAT[i % LINES]; lines[i / LINES][i % LINES] = l; }); pick(); }
        void round() {
            for (Line[] ls : lines) { Net[] m = new Net[LINES + 1]; for (int i = 0; i < LINES; i++) m[i] = ls[i].best; m[LINES] = best[ls[0].signal]; for (Line l : ls) l.mates = m; }
            IntStream.range(0, lines.length * LINES).parallel().forEach(i -> { for (int k = 0; k < 25; k++) lines[i / LINES][i % LINES].step(4); });
            rounds++; pick();                                              // the best ever seen is safe, so a line that has got nowhere for a while can start again
            for (int i = 0; i < lines.length; i++) for (Line l : lines[i]) if (l.births - l.lastGain > PATIENCE_BIRTHS) l.again(l.r.nextInt(3) == 0 ? best[i] : null);
        }
        private void pick() { for (int s = 0; s < best.length; s++) for (Line l : lines[s]) if (best[s] == null || l.best.cost < best[s].cost) best[s] = l.best; }
        long births() { long b = 0; for (Line[] l : lines) for (Line x : l) b += x.births; return b; }
        double bits() { double b = 0; for (Net n : best) b += n.bits; return b / sheet.used; }
    }

    // =====================================================================  NOTICING

    /** Anything that can sort a moment into kinds, each with its healthy odds. */
    interface Expert { int kinds(); int kind(long[] h, int now, int signal); }
    static Expert experts(Net[] nets) { return new Expert() { public int kinds() { return 8; } public int kind(long[] h, int now, int s) { return nets[s].kind(h, s); } }; }
    /** The plain rival: look at the whole panel as it is now, and remember what came next last time. */
    static Expert lookup(int width, int buckets) { return new Expert() { public int kinds() { return buckets; } public int kind(long[] h, int now, int s) { int x = now * 0x9E3779B1; return (x ^ x >>> 15) & buckets - 1; } }; }

    /**
     * The one who gets suspicious. For every signal and every kind of moment it keeps four running grudges: something is
     * happening too often, or too seldom, by a little or by a lot. A healthy tick wears a grudge down, an odd one adds to it.
     */
    static final class Watchman {
        final Expert e; final int width, kinds; final double[][] odds; final double[][][] hit, miss; final double[][][] grudge; final double[] worst; final int[] why, whyKind; final long[] h; int seen; double limit = 1e9;
        Watchman(Expert e, Log healthy) {
            this.e = e; width = healthy.width; kinds = e.kinds(); odds = new double[width][kinds]; hit = new double[4][width][kinds]; miss = new double[4][width][kinds]; grudge = new double[4][width][kinds]; worst = new double[width]; why = new int[width]; whyKind = new int[width]; h = new long[width];
            double[][] k = new double[width][kinds], n = new double[width][kinds];
            for (int t = 0; t < healthy.n; t++) { int x = healthy.rows[t]; if (t > WARMUP) for (int s = 0; s < width; s++) { int c = e.kind(h, healthy.rows[t - 1], s); n[s][c]++; k[s][c] += x >> s & 1; } shift(x); }
            for (int s = 0; s < width; s++) for (int c = 0; c < kinds; c++) { double p = (k[s][c] + .4) / (n[s][c] + .8); odds[s][c] = p; double o = p / (1 - p);
                double[] q = {o * 3 / (1 + o * 3), o / 3 / (1 + o / 3), p + .3 * (1 - p), p * .7};
                for (int j = 0; j < 4; j++) { hit[j][s][c] = Math.log(q[j] / p) / LOG2; miss[j][s][c] = Math.log((1 - q[j]) / (1 - p)) / LOG2; } }
            forget();
        }
        private final int[] run = new int[32];
        private void shift(int x) { for (int s = 0; s < width; s++) h[s] = roll(h[s], run, s, x >> s & 1); }
        /** Another watchman with the same training and a clean slate. */
        Watchman(Watchman o) { e = o.e; width = o.width; kinds = o.kinds; odds = o.odds; hit = o.hit; miss = o.miss; limit = o.limit; grudge = new double[4][width][kinds]; worst = new double[width]; why = new int[width]; whyKind = new int[width]; h = new long[width]; }
        void forget() { seen = 0; for (double[][] a : grudge) for (double[] b : a) Arrays.fill(b, 0); Arrays.fill(worst, 0); }
        int last; final double[] surprise = new double[32];
        /** Show it the panel. Returns the signal it is most suspicious about; "worst" says how suspicious. */
        int see(int x) {
            int top = 0; if (seen > WARMUP) for (int s = 0; s < width; s++) { int c = e.kind(h, last, s); boolean on = (x >> s & 1) == 1; surprise[s] = -Math.log(on ? odds[s][c] : 1 - odds[s][c]) / LOG2;
                for (int j = 0; j < 4; j++) { double v = grudge[j][s][c] + (on ? hit : miss)[j][s][c]; grudge[j][s][c] = Math.max(0, v); }
                double w = 0; for (int j = 0; j < 4; j++) for (int q = 0; q < (kinds > 8 ? 1 : kinds); q++) { int y = kinds > 8 ? c : q; if (grudge[j][s][y] > w) { w = grudge[j][s][y]; why[s] = j; whyKind[s] = y; } }
                worst[s] = w; if (w > worst[top]) top = s; }
            shift(x); last = x; seen++; return top;
        }
        /** What the trouble with a signal seems to be, in words. */
        String complaint(int s) { boolean on = (whyKind[s] & 1) == 1, often = why[s] % 2 == 0; return on ? often ? "stays on when it should go off" : "goes off when it should stay on" : often ? "comes on when it should stay off" : "fails to come on when it should"; }
        double calibrate(Log g) { forget(); double m = 0; for (int x : g.rows) m = Math.max(m, worst[see(x)]); forget(); return limit = m * 1.2; }
    }

    /** The ordinary sort of alarm: the shortest and longest that each signal has ever stayed on or off. */
    static final class Watchdog {
        final int width; final int[][] lo, hi; int[] run; int last; int seen;
        Watchdog(Log a, Log b) { width = a.width; lo = new int[2][width]; hi = new int[2][width]; run = new int[width]; for (int[] l : lo) Arrays.fill(l, 1 << 30); for (Log g : new Log[]{a, b}) { int[] q = new int[width]; int c = 0; for (int t = 1; t < g.n; t++) for (int s = 0; s < width; s++) { int v = g.rows[t - 1] >> s & 1; q[s]++; if ((g.rows[t] >> s & 1) != v) { if ((c >> s & 1) == 1) { lo[v][s] = Math.min(lo[v][s], q[s]); hi[v][s] = Math.max(hi[v][s], q[s]); } c |= 1 << s; q[s] = 0; } } } }
        Watchdog(Watchdog o) { width = o.width; lo = o.lo; hi = o.hi; run = new int[width]; }
        private int counted; String complaint = "";
        void forget() { seen = 0; counted = 0; Arrays.fill(run, 0); }
        /** The signal that has broken its limits, or -1. */
        int see(int x) { int bad = -1; if (seen > 0) for (int s = 0; s < width; s++) { int v = last >> s & 1; run[s]++; if (run[s] > hi[v][s] * 1.1) { bad = s; complaint = "has been " + (v == 1 ? "on" : "off") + " for too long"; } if ((x >> s & 1) != v) { if ((counted >> s & 1) == 1 && run[s] < lo[v][s] / 1.1) { bad = s; complaint = "was " + (v == 1 ? "on" : "off") + " for too short a time"; } counted |= 1 << s; run[s] = 0; } } last = x; seen++; return bad; }
    }

    // =====================================================================  RECORDINGS AS FILES

    static Log readCsv(File f) throws IOException {
        List<String> l = Files.readAllLines(f.toPath()); l.removeIf(String::isBlank); if (l.size() < 2) throw new IOException("That file is empty.");
        String[] names = l.get(0).replace("\uFEFF", "").split("[,;\t]", -1); for (int i = 0; i < names.length; i++) names[i] = names[i].replace("\"", "").trim();
        if (names.length > 30) throw new IOException("That file has " + names.length + " columns. Thirty is the most I can watch.");
        int[] rows = new int[l.size() - 1];
        for (int i = 1; i < l.size(); i++) { String[] c = l.get(i).split("[,;\t]", -1); if (c.length != names.length) throw new IOException("Line " + (i + 1) + " has " + c.length + " columns, and the first line has " + names.length + ".");
            for (int k = 0; k < c.length; k++) { String v = c[k].replace("\"", "").trim().toLowerCase(); if (v.equals("1") || v.equals("true") || v.equals("on")) rows[i - 1] |= 1 << k; else if (!v.equals("0") && !v.equals("false") && !v.equals("off")) throw new IOException("Line " + (i + 1) + ", column \"" + names[k] + "\" says \"" + c[k].trim() + "\". Every cell must be 0 or 1, on or off, true or false."); } }
        return new Log(names, rows);
    }
    static void writeCsv(Log g, File f) throws IOException { StringBuilder b = new StringBuilder(String.join(",", g.names)).append('\n'); for (int x : g.rows) { for (int s = 0; s < g.width; s++) b.append(s > 0 ? "," : "").append(x >> s & 1); b.append('\n'); } Files.writeString(f.toPath(), b); }

    /** Three healthy recordings: one to learn from, one to count the odds, one to decide how much suspicion is too much. */
    record Healthy(Log learn, Log count, Log limit) {
        static Healthy machine() { Log[] g = new Log[3]; IntStream.range(0, 3).parallel().forEach(i -> g[i] = Machine.record(i + 1, i == 0 ? 33_000 : 100_000, Fault.NONE)); return new Healthy(g[0], g[1], g[2]); }
        static Healthy split(Log g) throws IOException { if (g.n < 3000) throw new IOException("That recording has " + g.n + " lines. I need at least 3,000, and more is better."); int a = g.n * 2 / 5, b = g.n * 7 / 10; return new Healthy(new Log(g.names, Arrays.copyOfRange(g.rows, 0, a)), new Log(g.names, Arrays.copyOfRange(g.rows, a, b)), new Log(g.names, Arrays.copyOfRange(g.rows, b, g.n))); }
    }
    /** Everybody who has an opinion. */
    static final class Guards {
        final Net[] nets; final Watchman networks, table; final Watchdog stopwatch;
        Guards(Net[] nets, Healthy g) { this.nets = nets; networks = new Watchman(experts(nets), g.count); networks.calibrate(g.limit); table = new Watchman(lookup(g.learn.width, 32768), g.count); table.calibrate(g.limit); stopwatch = new Watchdog(g.count, g.limit); }
    }

    // =====================================================================  TRIALS

    static final int RUNS = 20, PATIENCE = 10_000;
    /** How long each guard took to notice, run by run, for one fault. -1 means it never did. Order: networks, stopwatch, table. */
    static int[][] trial(Guards g, Fault f, int runs, long seed) {
        int[][] d = new int[3][runs];
        IntStream.range(0, runs).parallel().forEach(q -> {
            Watchman n = new Watchman(g.networks), t = new Watchman(g.table); Watchdog w = new Watchdog(g.stopwatch); Machine m = new Machine(seed + q); for (int i = 0; i < 500; i++) m.tick();
            for (int[] x : d) x[q] = Integer.MIN_VALUE;
            for (int i = -1500; i < PATIENCE; i++) { if (i == 0) m.fault = f; m.tick(); int b = m.bits(); if (n.worst[n.see(b)] > n.limit && d[0][q] == Integer.MIN_VALUE) d[0][q] = i; if (w.see(b) >= 0 && d[1][q] == Integer.MIN_VALUE) d[1][q] = i; if (t.worst[t.see(b)] > t.limit && d[2][q] == Integer.MIN_VALUE) d[2][q] = i; }
        }); return d;
    }
    static int found(int[] d) { int c = 0; for (int x : d) if (x >= 0) c++; return c; }
    static int early(int[] d) { int c = 0; for (int x : d) if (x < 0 && x != Integer.MIN_VALUE) c++; return c; }
    static int typical(int[] d) { int[] k = Arrays.stream(d).filter(x -> x >= 0).sorted().toArray(); return k.length == 0 ? -1 : k[k.length / 2]; }

    // =====================================================================  LOOKS

    static final Color BG = new Color(0x14171A), PANEL = new Color(0x1C2126), EDGE = new Color(0x343C44), BUTTON = new Color(0x2A3138), TEXT = new Color(0xECEFEA), DIM = new Color(0x9AA6A6),
            LIME = new Color(0xB4DC5A), SKY = new Color(0x6CC5E8), RUST = new Color(0xF2764B), VIOLET = new Color(0xC39BFF), OFF = new Color(0x262D34);
    static final Font BODY = new Font(Font.SANS_SERIF, Font.PLAIN, 13), BOLD = BODY.deriveFont(Font.BOLD), SMALL = BODY.deriveFont(12f), BIG = BODY.deriveFont(Font.BOLD, 20f);

    static final class Flat extends JButton {
        Color ring = null;
        Flat(String t, Runnable r) { super(t); setFont(BODY); setForeground(TEXT); setContentAreaFilled(false); setBorderPainted(false); setFocusPainted(false); setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)); setBorder(new EmptyBorder(7, 12, 7, 12)); addActionListener(e -> r.run()); }
        @Override protected void paintComponent(Graphics g0) { Graphics2D g = smooth(g0); g.setColor(!isEnabled() ? PANEL : getModel().isRollover() ? EDGE : BUTTON); g.fillRoundRect(0, 0, getWidth(), getHeight(), 10, 10); if (ring != null || isFocusOwner()) { g.setColor(ring != null ? ring : DIM); g.setStroke(new BasicStroke(1.6f)); g.drawRoundRect(1, 1, getWidth() - 3, getHeight() - 3, 9, 9); } g.dispose(); setForeground(isEnabled() ? TEXT : DIM); super.paintComponent(g0); }
    }
    static Graphics2D smooth(Graphics g) { Graphics2D h = (Graphics2D) g.create(); h.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON); h.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON); return h; }
    /** Writes text in a column and returns the height below it. */
    static int write(Graphics2D g, String s, int x, int y, int wide) { FontMetrics m = g.getFontMetrics(); StringBuilder l = new StringBuilder(); for (String w : s.split(" ")) { if (l.length() > 0 && m.stringWidth(l + " " + w) > wide) { g.drawString(l.toString(), x, y); y += m.getHeight() + 1; l.setLength(0); } l.append(l.length() > 0 ? " " : "").append(w); } g.drawString(l.toString(), x, y); return y + m.getHeight() + 1; }
    static String commas(long n) { return String.format("%,d", n); }

    // =====================================================================  THE WINDOW

    static final int KEEP = 4096, LEARN_SECONDS = 30;
    Healthy healthy; School school; volatile Guards guards; volatile boolean learning; volatile double progress; double[] curve = new double[0]; final List<Double> history = Collections.synchronizedList(new ArrayList<>());
    Machine machine = new Machine(System.nanoTime()); Watchman networks; Watchdog stopwatch; boolean paused, secret, own; Log played; int playedAt; int generation;
    final int[] past = new int[KEEP], odd = new int[KEEP]; int ticks, brokeAt, networksAt = -1, stopwatchAt = -1, networksBlame, stopwatchBlame; String networksSay = "", stopwatchSay = "";
    double owed; int chosen = Machine.VALVE; final Map<Fault, int[][]> trials = new EnumMap<>(Fault.class); volatile boolean trying;
    final JFrame frame = new JFrame("Fault Lab"); final JTabbedPane tabs = new JTabbedPane(); final JLabel status = new JLabel(" "); final JSlider speed = new JSlider(0, 100, 38);
    final Map<Fault, Flat> buttons = new EnumMap<>(Fault.class); final JPanel faultPanel = new JPanel(); Flat pause, more, fix, surprise, reveal, runTrials; final Scene scene = new Scene(); final Brains brains = new Brains(); final Board board = new Board();

    void start() {
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE); JPanel root = new JPanel(new BorderLayout(0, 0)); root.setBackground(BG); frame.setContentPane(root);
        JPanel top = row(); JLabel t = new JLabel("Fault Lab"); t.setFont(BIG); t.setForeground(TEXT); top.add(t); status.setFont(BODY); status.setForeground(DIM); status.setBorder(new EmptyBorder(0, 14, 0, 0)); top.add(status); root.add(top, BorderLayout.NORTH);
        faultPanel.setLayout(new BoxLayout(faultPanel, BoxLayout.Y_AXIS)); faultPanel.setBackground(PANEL); faultPanel.setBorder(new EmptyBorder(12, 12, 12, 12));
        label("Break something"); for (Fault f : Fault.values()) if (f != Fault.NONE) { Flat b = new Flat(f.name, () -> smash(f, false)); b.setToolTipText(f.about); b.setHorizontalAlignment(SwingConstants.LEFT); buttons.put(f, b); add(b); }
        surprise = new Flat("Break one, don't tell me", () -> { Fault[] all = Fault.values(); smash(all[1 + new Random().nextInt(all.length - 1)], true); }); surprise.setHorizontalAlignment(SwingConstants.LEFT); add(surprise);
        reveal = new Flat("Go on, tell me", () -> { secret = false; refresh(); }); reveal.setHorizontalAlignment(SwingConstants.LEFT); add(reveal);
        faultPanel.add(Box.createVerticalStrut(10)); fix = new Flat("Mend it", this::mend); fix.setHorizontalAlignment(SwingConstants.LEFT); add(fix);
        root.add(faultPanel, BorderLayout.WEST);
        tabs.setUI(new javax.swing.plaf.basic.BasicTabbedPaneUI() { @Override protected void installDefaults() { super.installDefaults(); highlight = lightHighlight = shadow = darkShadow = focus = BG; contentBorderInsets = new Insets(0, 0, 0, 0); tabInsets = new Insets(8, 16, 8, 16); } @Override protected void paintTabBackground(Graphics g, int p, int i, int x, int y, int w, int h, boolean sel) { g.setColor(sel ? BUTTON : BG); g.fillRect(x, y, w, h); } @Override protected void paintTabBorder(Graphics g, int p, int i, int x, int y, int w, int h, boolean sel) { if (sel) { g.setColor(LIME); g.fillRect(x, y + h - 2, w, 2); } } @Override protected void paintFocusIndicator(Graphics g, int p, Rectangle[] r, int i, Rectangle a1, Rectangle b1, boolean sel) { } }); tabs.setBackground(BG); tabs.setForeground(TEXT); tabs.setOpaque(true);
        tabs.setFont(BODY); tabs.addTab("The machine", scene); tabs.addTab("The networks", brains); tabs.addTab("Trials", board); root.add(tabs, BorderLayout.CENTER);
        JPanel low = row(); pause = new Flat("Pause", () -> { paused = !paused; pause.setText(paused ? "Run" : "Pause"); }); low.add(pause); JLabel l = new JLabel("Speed"); l.setForeground(DIM); l.setFont(BODY); low.add(l); speed.setBackground(BG); speed.setPreferredSize(new Dimension(150, 26)); low.add(speed);
        more = new Flat("Learn for longer", () -> learn(false)); low.add(more); low.add(new Flat("Learn my own recording\u2026", this::openHealthy)); low.add(new Flat("Check a recording\u2026", this::openCheck)); low.add(new Flat("Back to the bottles", this::bottles)); runTrials = new Flat("Run the trials", this::runTrials); low.add(runTrials); root.add(low, BorderLayout.SOUTH);
        frame.setSize(1320, 880); frame.setMinimumSize(new Dimension(1080, 760)); frame.setLocationRelativeTo(null); frame.setVisible(true);
        bottles(); new javax.swing.Timer(25, e -> beat()).start();
    }
    private JPanel row() { JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 9)); p.setBackground(BG); return p; }
    private void label(String s) { JLabel l = new JLabel(s); l.setFont(BOLD); l.setForeground(DIM); l.setBorder(new EmptyBorder(0, 2, 8, 0)); faultPanel.add(l); }
    private void add(Flat b) { b.setMaximumSize(new Dimension(Integer.MAX_VALUE, 34)); b.setAlignmentX(0); faultPanel.add(b); faultPanel.add(Box.createVerticalStrut(5)); }

    void bottles() { own = false; played = null; machine = new Machine(System.nanoTime()); trials.clear(); healthy = null; chosen = Machine.VALVE; learn(true); }

    void learn(boolean fresh) {
        if (learning && !fresh) return; int mine = ++generation; learning = true; progress = 0; if (fresh) { guards = null; networks = null; stopwatch = null; school = null; history.clear(); ticks = 0; clearAlarms(); } refresh();
        Thread t = new Thread(() -> {
            Healthy g = healthy != null ? healthy : Healthy.machine(); School s = school; if (fresh || s == null) s = new School(g.learn, System.nanoTime() & 0xFFFFF);
            final School ready = s; SwingUtilities.invokeLater(() -> { if (mine == generation) { healthy = g; school = ready; } });
            long from = System.nanoTime(); while (mine == generation) { double p = (System.nanoTime() - from) / 1e9 / LEARN_SECONDS; if (p >= 1) break; progress = p; s.round(); history.add(s.bits()); }
            if (mine != generation) return; Net[] n = new Net[s.best.length]; for (int i = 0; i < n.length; i++) n[i] = s.best[i].copy(); Guards done = new Guards(n, g);
            SwingUtilities.invokeLater(() -> { if (mine != generation) return; guards = done; learning = false; trials.clear(); if (own) { networks = new Watchman(done.networks); stopwatch = new Watchdog(done.stopwatch); refresh(); } else mend(); });
        }, "learning"); t.setDaemon(true); t.start();
    }
    void clearAlarms() { networksAt = stopwatchAt = -1; brokeAt = ticks; }
    /** Puts the machine right, lets it settle, and wipes everybody's slate. */
    void mend() {
        machine.fault = Fault.NONE; secret = false; if (own) return; for (int i = 0; i < 400; i++) machine.tick();
        if (guards != null) { networks = new Watchman(guards.networks); stopwatch = new Watchdog(guards.stopwatch); for (int i = 0; i < WARMUP + 5; i++) step(false); } clearAlarms(); refresh();
    }
    void smash(Fault f, boolean hush) { if (guards == null || own) return; if (machine.fault != Fault.NONE || networksAt >= 0 || stopwatchAt >= 0) mend(); machine.fault = f; secret = hush; clearAlarms(); tabs.setSelectedIndex(0); if (paused) pause.doClick(); refresh(); }

    void refresh() {
        boolean ready = guards != null && !own; Fault f = machine.fault;
        for (var e : buttons.entrySet()) { e.getValue().setEnabled(ready); e.getValue().ring = !secret && f == e.getKey() ? RUST : null; } surprise.setEnabled(ready); surprise.ring = secret ? VIOLET : null; reveal.setEnabled(secret); fix.setEnabled(ready && (f != Fault.NONE || networksAt >= 0 || stopwatchAt >= 0)); more.setEnabled(!learning); runTrials.setEnabled(ready && !trying && !learning);
        frame.repaint();
    }
    void beat() {
        if (!paused && (!own || played != null)) { owed += Math.pow(10, .7 + speed.getValue() / 100.0 * 2.7) * .025; int n = (int) owed; owed -= n; for (int i = 0; i < n; i++) step(true); }
        status.setText(learning ? "Learning what healthy looks like: " + (int) (progress * 100) + "%" + (school == null ? "" : ", " + commas(school.births()) + " networks tried") : own ? played == null ? "Ready. Now open a recording to check." : playedAt >= played.n ? "Finished: " + commas(played.n) + " ticks checked." : "Checking tick " + commas(playedAt) + " of " + commas(played.n) : guards == null ? "" : machine.fault == Fault.NONE ? "Nothing is wrong. Break something." : secret ? "Something is wrong. Can they tell what?" : machine.fault.name + ". " + machine.fault.about);
        tabs.getSelectedComponent().repaint();
    }
    void step(boolean loud) {
        int x; if (own) { if (played == null || playedAt >= played.n) return; x = played.rows[playedAt++]; } else { machine.tick(); x = machine.bits(); }
        int m = 0; if (networks != null) {
            int top = networks.see(x); for (int s = 0; s < networks.width; s++) if (networks.surprise[s] > 6 && networks.seen > WARMUP + 1) m |= 1 << s;
            if (loud && networksAt < 0 && networks.worst[top] > networks.limit) { networksAt = ticks; networksBlame = top; networksSay = networks.complaint(top); refresh(); }
            int d = stopwatch.see(x); if (loud && stopwatchAt < 0 && d >= 0) { stopwatchAt = ticks; stopwatchBlame = d; stopwatchSay = stopwatch.complaint; refresh(); }
        }
        past[ticks % KEEP] = x; odd[ticks % KEEP] = m; ticks++;
    }

    File ask(String title) { JFileChooser c = new JFileChooser(); c.setDialogTitle(title); return c.showOpenDialog(frame) == JFileChooser.APPROVE_OPTION ? c.getSelectedFile() : null; }
    void say(String s) { JOptionPane.showMessageDialog(frame, s, "Fault Lab", JOptionPane.INFORMATION_MESSAGE); }
    void openHealthy() { File f = ask("A recording of the machine when it was healthy (CSV of 0s and 1s, names on the first line)"); if (f == null) return; try { useHealthy(readCsv(f)); } catch (Exception e) { say(e.getMessage()); } }
    void useHealthy(Log g) throws IOException { Healthy h = Healthy.split(g); own = true; played = null; machine.fault = Fault.NONE; secret = false; trials.clear(); healthy = h; chosen = 0; learn(true); }
    void openCheck() { if (!own || guards == null) { say("First let me learn from a healthy recording of the same machine."); return; } File f = ask("The recording to check"); if (f == null) return; try { check(readCsv(f)); } catch (Exception e) { say(e.getMessage()); } }
    void check(Log g) throws IOException { if (!Arrays.equals(g.names, healthy.learn.names)) throw new IOException("Those columns are not the ones I learned: I need " + String.join(", ", healthy.learn.names) + "."); played = g; playedAt = 0; ticks = 0; networks = new Watchman(guards.networks); stopwatch = new Watchdog(guards.stopwatch); clearAlarms(); tabs.setSelectedIndex(0); refresh(); }
    void runTrials() { Guards g = guards; if (g == null || trying) return; tabs.setSelectedIndex(2); trials.clear(); trying = true; refresh(); Thread t = new Thread(() -> { for (Fault f : Fault.values()) { int[][] d = trial(g, f, f == Fault.NONE ? 100 : RUNS, 50_000); SwingUtilities.invokeLater(() -> { if (guards == g) trials.put(f, d); }); } SwingUtilities.invokeLater(() -> { trying = false; refresh(); }); }, "trials"); t.setDaemon(true); t.start(); }

    String[] names() { return own && healthy != null ? healthy.learn.names : Machine.NAMES; }

    /** The bottling line, and under it the fifteen signals, which are all that the networks get to see. */
    final class Scene extends JPanel {
        Scene() { setBackground(BG); addMouseListener(new MouseAdapter() { @Override public void mousePressed(MouseEvent e) { int s = (e.getY() - tracesAt) / rowTall; if (e.getY() >= tracesAt && s < names().length) { chosen = s; tabs.setSelectedIndex(1); } } }); }
        int tracesAt = 330, rowTall = 26;
        @Override protected void paintComponent(Graphics g0) {
            super.paintComponent(g0); Graphics2D g = smooth(g0); int w = getWidth(), h = getHeight(); String[] names = names();
            int alarms = 64; tracesAt = own ? 40 : 300; rowTall = Math.max(12, Math.min(28, (h - tracesAt - alarms - 34) / names.length)); if (!own) line(g, w);
            g.setFont(SMALL); g.setColor(DIM); g.drawString(own ? "The signals in your recording" : "All that the networks can see", 20, tracesAt - 12); String sus = "Suspicion"; g.drawString(sus, w - 150, tracesAt - 12);
            int left = 118, right = w - 170, px = 4, n = Math.min(ticks, (right - left) / px); 
            for (int s = 0; s < names.length; s++) { int y = tracesAt + s * rowTall, tall = rowTall - 8; g.setColor(DIM); String nm = names[s]; if (nm.length() > 13) nm = nm.substring(0, 12) + "\u2026"; g.setFont(SMALL); g.drawString(nm, 20, y + tall);
                g.setColor(OFF); g.fillRect(left, y + tall - 1, right - left, 1);
                for (int k = 0; k < n; k++) { int t = ticks - 1 - k, x = right - (k + 1) * px; boolean on = (past[Math.floorMod(t, KEEP)] >> s & 1) == 1, o = (odd[Math.floorMod(t, KEEP)] >> s & 1) == 1; if (on) { g.setColor(SKY); g.fillRect(x, y, px, tall); } if (o) { g.setColor(RUST); g.fillRect(x, y - 2, px, tall + 4); } }
                double v = networks == null ? 0 : Math.min(1, networks.worst[s] / networks.limit); g.setColor(OFF); g.fillRoundRect(w - 150, y + tall / 2 - 4, 130, 9, 9, 9); g.setColor(v >= 1 ? RUST : LIME); if (v > .01) g.fillRoundRect(w - 150, y + tall / 2 - 4, Math.max(9, (int) (130 * v)), 9, 9, 9); }
            for (int at : new int[]{own ? -1 : machine.fault == Fault.NONE ? -1 : brokeAt}) if (at >= 0 && ticks - at < n) { int x = right - (ticks - at) * px; g.setColor(TEXT); g.setStroke(new BasicStroke(1f, 0, 0, 1, new float[]{4, 4}, 0)); g.drawLine(x, tracesAt - 4, x, tracesAt + rowTall * names.length); }
            int y = h - alarms - 10, half = (w - 50) / 2; verdict(g, 20, y, half, alarms, "The networks", networksAt, networksBlame, networksSay, names); verdict(g, 30 + half, y, half, alarms, "The stopwatch", stopwatchAt, stopwatchBlame, stopwatchSay, names); g.dispose();
        }
        void verdict(Graphics2D g, int x, int y, int w, int h, String who, int at, int blame, String say, String[] names) {
            boolean a = at >= 0; g.setColor(PANEL); g.fillRoundRect(x, y, w, h, 12, 12); g.setColor(a ? RUST : guards == null ? EDGE : LIME); g.fillOval(x + 16, y + h / 2 - 9, 18, 18); g.setFont(BOLD); g.setColor(TEXT); String when = !a ? guards == null ? ": still learning" : ": all's well" : own ? ": alarm at line " + commas(at + 2) : ": alarm" + (machine.fault == Fault.NONE ? "" : " after " + commas(at - brokeAt + 1) + (at == brokeAt ? " tick" : " ticks")); g.drawString(who + when, x + 48, y + 26); g.setFont(BODY); g.setColor(DIM);
            g.drawString(a ? names[blame] + " " + say + "." : who.equals("The networks") ? "Each one guesses what its signal will do next." : "It knows the longest and shortest time each signal stays on or off.", x + 48, y + 47);
        }
        void line(Graphics2D g, int w) {
            Machine m = machine; double u = (w - 330) / 46.0; int x0 = 30, by = 226; g.setColor(PANEL); g.fillRoundRect(16, 12, w - 32, 254, 14, 14);
            g.setColor(EDGE); g.fillRoundRect(x0, by, (int) (46 * u) + 30, 12, 12, 12); g.setColor(m.panel[Machine.BELT] ? LIME : DIM); g.setFont(SMALL); g.drawString(m.panel[Machine.BELT] ? "belt moving" : "belt stopped", x0, by + 30);
            for (Machine.Bottle b : new ArrayList<>(m.bottles)) { int x = (int) (x0 + (b.at - 2) * u) + 6, bw = (int) Math.max(14, u * 1.5), top = by - 58; g.setColor(new Color(0x2F3942)); g.fillRoundRect(x, top + 12, bw, 46, 9, 9); int f = (int) (40 * Math.min(1, b.level)); g.setColor(SKY); g.fillRoundRect(x + 2, by - 2 - f, bw - 4, f, 6, 6); g.setColor(DIM); g.setStroke(new BasicStroke(1.4f)); g.drawRoundRect(x, top + 12, bw, 46, 9, 9); g.drawRect(x + bw / 2 - 4, top + 3, 8, 9); if (b.cap) { g.setColor(LIME); g.fillRoundRect(x + bw / 2 - 6, top - 2, 12, 7, 4, 4); } }
            int fx = (int) (x0 + (Machine.FILLER) * u) , cx = (int) (x0 + Machine.CAPSTAND * u), gx = (int) (x0 + Machine.GATEPOST * u);
            g.setColor(EDGE); g.fillRect(fx, 60, 14, 84); g.setColor(m.panel[Machine.VALVE] ? SKY : DIM); g.fillRoundRect(fx - 7, 108, 28, 16, 6, 6); if (m.panel[Machine.VALVE]) g.fillRect(fx + 4, 124, 6, 54); word(g, "filler", fx + 7);
            int d = m.panel[Machine.CAPPER] ? 26 : 0; g.setColor(EDGE); g.fillRect(cx, 60, 14, 62 + d); g.setColor(m.panel[Machine.CAPPER] ? LIME : DIM); g.fillRoundRect(cx - 8, 118 + d, 30, 16, 6, 6); word(g, "capper", cx + 7);
            boolean open = m.panel[Machine.GATE]; g.setColor(open ? RUST : DIM); g.setStroke(new BasicStroke(6, BasicStroke.CAP_ROUND, 0)); g.drawLine(gx, by + 14, gx + (open ? 8 : 34), by + (open ? 36 : 14)); word(g, "reject gate", gx + 10);
            int tx = w - 252; g.setColor(BG); g.fillRoundRect(tx, 56, 92, 150, 12, 12); int lv = (int) (146 * Math.min(1, m.tank / 100)); g.setColor(m.fault == Fault.LEAK && !secret ? RUST : SKY); g.fillRoundRect(tx + 2, 204 - lv, 88, lv, 10, 10); g.setColor(DIM); g.setStroke(new BasicStroke(1.5f)); g.drawRoundRect(tx, 56, 92, 150, 12, 12); word(g, "tank", tx + 46); g.setColor(m.panel[Machine.PUMP] ? LIME : DIM); g.setFont(SMALL); g.drawString(m.panel[Machine.PUMP] ? "pump running" : "pump resting", tx, 226);
            int hx = w - 118; g.setColor(BG); g.fillRoundRect(hx + 24, 56, 16, 150, 16, 16); int hv = (int) (146 * Math.max(.03, Math.min(1, (m.heat - 55) / 25))); g.setColor(RUST); g.fillRoundRect(hx + 26, 204 - hv, 12, hv, 12, 12); word(g, "warmth", hx + 32); g.setColor(m.panel[Machine.HEATER] ? RUST : DIM); g.drawString(m.panel[Machine.HEATER] ? "heater on" : "heater off", hx, 226);
            g.setColor(DIM); g.drawString(commas(m.good) + " capped bottles out,  " + m.bad + " rejected,  " + m.escaped + " out of the door without a cap", x0 + 110, by + 30);
        }
        void word(Graphics2D g, String s, int x) { g.setFont(SMALL); g.setColor(DIM); g.drawString(s, x - g.getFontMetrics().stringWidth(s) / 2, 44); }
    }

    static String wire(int w, String[] names) { int s = w / LAGS, k = w % LAGS; return names[s] + (k == 0 ? " now" : k < RECENT ? ", " + k + (k == 1 ? " tick ago" : " ticks ago") : " unchanged for " + STEADY[k - RECENT]); }
    /** What a gate's four-line table amounts to. */
    static String rule(int r) { return switch (r) { case 0 -> "never"; case 1 -> "neither"; case 2 -> "2nd, not 1st"; case 3 -> "not 1st"; case 4 -> "1st, not 2nd"; case 5 -> "not 2nd"; case 6 -> "they differ"; case 7 -> "not both"; case 8 -> "both"; case 9 -> "they agree"; case 10 -> "2nd"; case 11 -> "2nd, or not 1st"; case 12 -> "1st"; case 13 -> "1st, or not 2nd"; case 14 -> "either"; default -> "always"; }; }

    /** One network at a time: its wires, its gates, and what it has learned to expect. */
    final class Brains extends JPanel {
        Brains() { setBackground(BG); addMouseListener(new MouseAdapter() { @Override public void mousePressed(MouseEvent e) { int s = (e.getY() - 50) / tall(); if (e.getX() < 170 && e.getY() >= 50 && s < names().length) { chosen = s; repaint(); } } }); }
        int tall() { return Math.max(14, Math.min(30, (getHeight() - 60) / names().length)); }
        @Override protected void paintComponent(Graphics g0) {
            super.paintComponent(g0); Graphics2D g = smooth(g0); int w = getWidth(), h = getHeight(); String[] names = names(); School sc = school; if (chosen >= names.length) chosen = 0; g.setFont(SMALL); g.setColor(DIM); g.drawString("One network per signal", 20, 32);
            for (int s = 0; s < names.length; s++) { int y = 50 + s * tall(); if (s == chosen) { g.setColor(BUTTON); g.fillRoundRect(12, y, 150, tall() - 2, 8, 8); } g.setColor(s == chosen ? TEXT : DIM); String nm = names[s]; if (nm.length() > 17) nm = nm.substring(0, 16) + "\u2026"; g.drawString(nm, 20, y + tall() / 2 + 4); }
            if (sc == null || sc.best.length != names.length) { g.setColor(DIM); g.setFont(BODY); g.drawString("Recording a healthy machine\u2026", 200, 60); g.dispose(); return; }
            Net n = guards != null && !learning ? guards.nets[chosen] : sc.best[chosen]; int m = n.active(); g.setFont(BIG); g.setColor(TEXT); g.drawString("What will " + names[chosen] + " do next?", 200, 40); g.setFont(BODY); g.setColor(DIM); g.drawString(n.size == 0 ? "It needs no gates at all: two wires are enough." : n.size + (n.size == 1 ? " gate" : " gates") + " in use. Each asks its two wires a question, and passes on a yes or a no.", 200, 62);
            int[] depth = new int[GATES]; int deep = 0; for (int i = 0; i < GATES; i++) if ((m >> i & 1) == 1) { depth[i] = 1 + Math.max(n.a[i] >= n.inputs ? depth[n.a[i] - n.inputs] : 0, n.b[i] >= n.inputs ? depth[n.b[i] - n.inputs] : 0); deep = Math.max(deep, depth[i]); }
            TreeSet<Integer> in = new TreeSet<>(); for (int i = 0; i < GATES; i++) if ((m >> i & 1) == 1) { if (n.a[i] < n.inputs) in.add(n.a[i]); if (n.b[i] < n.inputs) in.add(n.b[i]); } if (n.one < n.inputs) in.add(n.one); if (n.two < n.inputs) in.add(n.two);
            int top = 88, bottom = h - 268, x0 = 200, gx = 420, ax = w - 120; Map<Integer, Point> at = new HashMap<>(); int k = 0; for (int i : in) at.put(i, new Point(gx - 14, top + (int) ((k++ + .5) * (bottom - top) / in.size())));
            double wide = Math.min(170, (ax - gx - 60) / (double) Math.max(1, deep)); int[] per = new int[GATES + 2], idx = new int[GATES + 2]; for (int i = 0; i < GATES; i++) if ((m >> i & 1) == 1) per[depth[i]]++;
            int bw = (int) Math.min(116, wide - 26); for (int i = 0; i < GATES; i++) if ((m >> i & 1) == 1) { int d = depth[i]; at.put(n.inputs + i, new Point((int) (gx + 40 + (d - 1) * wide) + bw, top + (int) ((idx[d]++ + .5) * (bottom - top) / per[d]) + (d % 2 == 0 ? 14 : 0))); }
            Point o1 = new Point(ax, top + (bottom - top) / 3), o2 = new Point(ax, top + 2 * (bottom - top) / 3); g.setStroke(new BasicStroke(1.6f));
            for (int i = 0; i < GATES; i++) if ((m >> i & 1) == 1) { Point p = at.get(n.inputs + i); wireTo(g, at.get(n.a[i]), p.x - bw, p.y - 8, SKY); wireTo(g, at.get(n.b[i]), p.x - bw, p.y + 8, VIOLET); } wireTo(g, at.get(n.one), o1.x, o1.y, LIME); wireTo(g, at.get(n.two), o2.x, o2.y, LIME);
            g.setFont(SMALL); for (int i : in) { Point p = at.get(i); String s = wire(i, names); g.setColor(TEXT); g.drawString(s, Math.max(x0 - 20, p.x - 6 - g.getFontMetrics().stringWidth(s)), p.y + 4); g.setColor(DIM); g.fillOval(p.x - 3, p.y - 3, 6, 6); }
            for (int i = 0; i < GATES; i++) if ((m >> i & 1) == 1) { Point p = at.get(n.inputs + i); g.setColor(BUTTON); g.fillRoundRect(p.x - bw, p.y - 17, bw, 34, 10, 10); g.setColor(EDGE); g.drawRoundRect(p.x - bw, p.y - 17, bw, 34, 10, 10); g.setColor(TEXT); String s = rule(n.rule[i]); g.setFont(SMALL); while (g.getFontMetrics().stringWidth(s) > bw - 8 && g.getFont().getSize() > 9) g.setFont(g.getFont().deriveFont(g.getFont().getSize2D() - 1)); g.drawString(s, p.x - bw / 2 - g.getFontMetrics().stringWidth(s) / 2, p.y + 4); }
            g.setFont(SMALL); g.setColor(LIME); g.drawString("answer A", o1.x + 8, o1.y + 4); g.drawString("answer B", o2.x + 8, o2.y + 4);
            int y = h - 236; g.setColor(PANEL); int left = (w - 220) * 3 / 5; g.fillRoundRect(200, y, left, 222, 12, 12); g.setFont(BOLD); g.setColor(TEXT); g.drawString("What it expects", 216, y + 24); g.setFont(SMALL); g.setColor(DIM); int c1 = 216, c2 = 216 + left / 5, c3 = 216 + left * 2 / 5, c4 = 216 + left * 7 / 10; g.drawString("answers", c1, y + 46); g.drawString("signal is", c2, y + 46); g.drawString("chance of a change", c3, y + 46); g.drawString("share of the time", c4, y + 46);
            long all = 0; for (long c : n.count) all += c; int q = 0; for (int e = 0; e < 8; e++) { if (n.count[e] == 0) continue; int yy = y + 66 + 19 * q++; double p = (e & 1) == 1 ? 1 - n.odds[e] : n.odds[e]; g.setColor(DIM); g.drawString(((e & 4) != 0 ? "yes" : "no") + ", " + ((e & 2) != 0 ? "yes" : "no"), c1, yy); g.setColor((e & 1) == 1 ? SKY : DIM); g.drawString((e & 1) == 1 ? "on" : "off", c2, yy); g.setColor(OFF); g.fillRoundRect(c3, yy - 9, 70, 9, 6, 6); g.setColor(LIME); if (p > .015) g.fillRoundRect(c3, yy - 9, Math.max(6, (int) (70 * p)), 9, 6, 6); g.setColor(TEXT); g.drawString(p < .001 ? "never" : p > .999 ? "always" : String.format(p < .1 || p > .9 ? "%.1f%%" : "%.0f%%", p * 100), c3 + 78, yy); double sh = 100.0 * n.count[e] / all; g.setColor(DIM); g.drawString(sh < .1 ? "less than 0.1%" : String.format("%.1f%%", sh), c4, yy); }
            int cx = 212 + left, cw = w - cx - 16; g.setColor(PANEL); g.fillRoundRect(cx, y, cw, 222, 12, 12); g.setFont(BOLD); g.setColor(TEXT); g.drawString("Learning", cx + 16, y + 24); g.setFont(SMALL); Double[] v; synchronized (history) { v = history.toArray(new Double[0]); } if (v.length > 2) { double hi = v[Math.min(v.length - 1, v.length / 100)], lo = v[v.length - 1] * .97; g.setColor(DIM); write(g, String.format("Surprise per tick is down to %.2f bits, over all the signals.", v[v.length - 1]), cx + 16, y + 44, cw - 30); Path2D path = new Path2D.Double(); int gw = cw - 32; for (int i = 0; i <= gw; i++) { double q1 = v[(int) ((long) i * (v.length - 1) / gw)], yy = y + 206 - 118 * Math.min(1, Math.max(0, (q1 - lo) / Math.max(1e-9, hi - lo))); if (i == 0) path.moveTo(cx + 16, yy); else path.lineTo(cx + 16 + i, yy); } g.setColor(LIME); g.setStroke(new BasicStroke(2f)); g.draw(path); }
            g.dispose();
        }
        void wireTo(Graphics2D g, Point a, int x, int y, Color c) { if (a == null) return; double d = Math.max(20, (x - a.x) / 2.0); g.setColor(new Color(c.getRed(), c.getGreen(), c.getBlue(), 170)); g.draw(new CubicCurve2D.Double(a.x, a.y, a.x + d, a.y, x - d, y, x, y)); }
    }

    /** The networks against two plainer guards, over many machines. */
    final class Board extends JPanel {
        Board() { setBackground(BG); }
        @Override protected void paintComponent(Graphics g0) {
            super.paintComponent(g0); Graphics2D g = smooth(g0); int w = getWidth(); g.setFont(BIG); g.setColor(TEXT); g.drawString("Who notices first?", 24, 40); g.setFont(BODY); g.setColor(DIM); int y = write(g, "Every fault is tried on " + RUNS + " machines, for " + commas(PATIENCE) + " ticks each. The figure is the typical number of ticks before the alarm; a bottle comes by about every 24. The stopwatch knows the shortest and longest time each signal stays on or off. The table remembers what followed every pattern on the panel.", 24, 64, w - 48);
            int[] c = {24, 24 + (w - 48) * 34 / 100, 24 + (w - 48) * 56 / 100, 24 + (w - 48) * 78 / 100}; y += 20; g.setFont(BOLD); g.setColor(TEXT); String[] who = {"Fault", "Networks", "Stopwatch", "Table"}; for (int i = 0; i < 4; i++) g.drawString(who[i], c[i], y); y += 14;
            for (Fault f : Fault.values()) { if (f == Fault.NONE) continue; int[][] d = trials.get(f); g.setColor(PANEL); g.fillRoundRect(14, y, w - 28, 32, 8, 8); g.setFont(BODY); g.setColor(TEXT); g.drawString(f.name, c[0], y + 21); if (d != null) { int best = Integer.MAX_VALUE; for (int[] x : d) if (found(x) == RUNS - early(x)) best = Math.min(best, typical(x) < 0 ? Integer.MAX_VALUE : typical(x));
                    for (int i = 0; i < 3; i++) { int k = found(d[i]), t = typical(d[i]); g.setColor(k == 0 ? RUST : t == best ? LIME : TEXT); g.drawString(k == 0 ? "never noticed" : commas(t) + (k < RUNS ? "  (found " + k + " of " + RUNS + ")" : ""), c[i + 1], y + 21); } } else { g.setColor(DIM); g.drawString(trying ? "\u2026" : "", c[1], y + 21); } y += 37; }
            int[][] d = trials.get(Fault.NONE); y += 18; g.setColor(DIM); if (d != null) { g.drawString("False alarms, on 100 healthy machines", c[0], y); g.setColor(TEXT); for (int i = 0; i < 3; i++) g.drawString("" + (found(d[i]) + early(d[i])), c[i + 1], y); } else if (!trying) g.drawString(own ? "The trials use the bottling line. Press \u201cBack to the bottles\u201d first." : guards == null ? "Still learning." : "Press \u201cRun the trials\u201d. It takes a few seconds.", 24, y);
            g.dispose();
        }
    }

    // =====================================================================  WITHOUT THE WINDOW

    static Net[] study(Healthy g, int seconds, long seed) { School s = new School(g.learn, seed); long end = System.nanoTime() + seconds * 1_000_000_000L; while (System.nanoTime() < end) s.round(); System.out.printf("Tried %,d networks in %d seconds. Surprise: %.2f bits a tick.%n", s.births(), seconds, s.bits()); return s.best; }
    static void printTrials(int seconds, long seed) {
        Guards g = new Guards(study(Healthy.machine(), seconds, seed), Healthy.machine()); System.out.printf("%-24s %-22s %-22s %-22s%n", "Fault", "Networks", "Stopwatch", "Table");
        for (Fault f : Fault.values()) { if (f == Fault.NONE) continue; int[][] d = trial(g, f, RUNS, 50_000); System.out.printf("%-24s", f.name); for (int[] x : d) System.out.printf(" %-22s", found(x) == 0 ? "never" : commas(typical(x)) + " (" + found(x) + "/" + RUNS + ")"); System.out.println(); }
        int[][] d = trial(g, Fault.NONE, 100, 50_000); System.out.printf("%-24s", "False alarms in 100"); for (int[] x : d) System.out.printf(" %-22s", found(x) + early(x)); System.out.println();
    }
    static void check(Log healthy, Log other, int seconds) throws IOException {
        if (!Arrays.equals(healthy.names, other.names)) throw new IOException("The two recordings have different columns."); Healthy h = Healthy.split(healthy); Guards g = new Guards(study(h, seconds, 1), h); Watchman n = g.networks; Watchdog s = g.stopwatch; n.forget(); s.forget(); boolean a = false, b = false;
        for (int t = 0; t < other.n; t++) { int top = n.see(other.rows[t]); if (!a && n.worst[top] > n.limit) { a = true; System.out.println("Networks: alarm at line " + (t + 2) + ". " + other.names[top] + " " + n.complaint(top) + "."); } int d = s.see(other.rows[t]); if (!b && d >= 0) { b = true; System.out.println("Stopwatch: alarm at line " + (t + 2) + ". " + other.names[d] + " " + s.complaint + "."); } }
        if (!a) System.out.println("Networks: nothing odd."); if (!b) System.out.println("Stopwatch: nothing odd.");
    }
    static void test() throws Exception {
        int bad = 0; Log g = Machine.record(9, 8000, Fault.NONE); Sheet sheet = new Sheet(g); long wrong = 0;
        for (int s = 0; s < g.width; s++) { Line l = new Line(sheet, s, s); l.heat = 20; for (int i = 0; i < 300; i++) l.step(4); Net n = l.now; long[] h = new long[g.width], count = new long[8], ones = new long[8]; int[] run = new int[g.width]; for (int t = 0; t < WARMUP + sheet.used; t++) { for (int k = 0; k < g.width; k++) h[k] = roll(h[k], run, k, g.rows[t] >> k & 1); if (t >= WARMUP) { int e = n.kind(h, s); count[e]++; ones[e] += g.rows[t + 1] >> s & 1; } } l.judge(n); for (int e = 0; e < 8; e++) { if (count[e] != n.count[e]) wrong++; if (Math.abs((ones[e] + .4) / (count[e] + .8) - n.odds[e]) > 1e-12) wrong++; } }
        System.out.println("64 moments at once agrees with one at a time: " + (wrong == 0)); if (wrong > 0) bad++;
        File f = File.createTempFile("fault", ".csv"); writeCsv(g, f); Log back = readCsv(f); f.delete(); boolean same = Arrays.equals(back.rows, g.rows) && Arrays.equals(back.names, g.names); System.out.println("Recording survives a trip through a file: " + same); if (!same) bad++;
        boolean again = Arrays.equals(Machine.record(5, 5000, Fault.LEAK).rows, Machine.record(5, 5000, Fault.LEAK).rows); System.out.println("Same seed, same machine: " + again); if (!again) bad++;
        Healthy h = Healthy.machine(); Guards w = new Guards(study(h, 10, 1), h); int[][] q = trial(w, Fault.NONE, 40, 9000), v = trial(w, Fault.EYE, 20, 9000); int fa = found(q[0]) + early(q[0]); System.out.println("False alarms on 40 healthy machines: " + fa + "; dirty eye found: " + found(v[0]) + " of 20"); if (fa > 4 || found(v[0]) < 18) bad++;
        System.out.println(bad == 0 ? "All good." : bad + " problems."); System.exit(bad);
    }
    public static void main(String[] a) throws Exception {
        try {
            if (a.length > 0) switch (a[0]) {
                case "--test" -> { test(); return; }
                case "--trials" -> { printTrials(a.length > 1 ? Integer.parseInt(a[1]) : LEARN_SECONDS, a.length > 2 ? Long.parseLong(a[2]) : 1); return; }
                case "--record" -> { writeCsv(Machine.record(System.nanoTime(), Integer.parseInt(a[2]), a.length > 3 ? Fault.valueOf(a[3].toUpperCase()) : Fault.NONE), new File(a[1])); return; }
                case "--check" -> { check(readCsv(new File(a[1])), readCsv(new File(a[2])), a.length > 3 ? Integer.parseInt(a[3]) : LEARN_SECONDS); return; }
                default -> { System.out.println("java FaultLab.java\n  --test\n  --trials [seconds] [seed]\n  --record file.csv ticks [" + Arrays.stream(Fault.values()).map(Enum::name).collect(Collectors.joining("|")) + "]\n  --check healthy.csv other.csv [seconds]"); return; }
            }
        } catch (IOException | RuntimeException e) { System.err.println(e.getMessage()); System.exit(1); }
        SwingUtilities.invokeLater(() -> new FaultLab().start());
    }
}
