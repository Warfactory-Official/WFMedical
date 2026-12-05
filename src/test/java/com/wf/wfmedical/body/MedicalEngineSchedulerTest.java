package com.wf.wfmedical.body;

import com.wf.wfmedical.body.attachment.MedicalData;
import com.wf.wfmedical.body.limb.LimbType;
import com.wf.wfmedical.support.Fixtures;
import com.wf.wfmedical.support.TestConfig;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MedicalEngineSchedulerTest {

    private static final int INTERVAL = 10;

    @BeforeAll
    static void config() {
        TestConfig.load();
    }

    private static UUID id(int i) {
        return new UUID(0x9E3779B97F4A7C15L * (i + 1), 0xC2B2AE3D27D4EB4FL ^ i);
    }

    private static MedicalProfile woundedProfile() {
        MedicalProfile p = Fixtures.profile();
        Fixtures.wound(p, Fixtures.registry(), LimbType.LEFT_ARM, "laceration_large", 0.8F);
        Fixtures.wound(p, Fixtures.registry(), LimbType.TORSO, "internal_bleeding", 0.5F);
        p.recompute(Fixtures.params());
        return p;
    }

    private static MedicalData data(MedicalProfile p) {
        MedicalData d = new MedicalData();
        d.setProfile(p);
        return d;
    }

    private static void step(MedicalData d, PhysiologyParams params, long now) {
        MedicalTick.run(d, params, new MedicalTick.Input(now, INTERVAL, 15, 1.0F, 20.0F, () -> 1.0F));
    }

    @Test
    void eachPlayerTicksExactlyOncePerInterval() {
        for (int i = 0; i < 50; i++) {
            int n = 0;
            for (int t = 0; t < INTERVAL * 7; t++) {
                if (MedicalTick.due(t, id(i), INTERVAL)) {
                    n++;
                }
            }
            assertEquals(7, n);
        }
    }

    @Test
    void phaseSpreadsPlayersAcrossTheInterval() {
        int players = 100;
        int[] perTick = new int[INTERVAL];
        for (int i = 0; i < players; i++) {
            for (int t = 0; t < INTERVAL; t++) {
                if (MedicalTick.due(t, id(i), INTERVAL)) {
                    perTick[t]++;
                }
            }
        }
        int max = 0;
        for (int c : perTick) {
            max = Math.max(max, c);
        }
        assertTrue(max <= 2 * players / INTERVAL, "max players per tick " + max);
    }

    @Test
    void phaseShiftOnlyChangesWhenNotWhatIsSimulated() {
        PhysiologyParams params = Fixtures.params();
        MedicalProfile a = woundedProfile();
        MedicalProfile b = woundedProfile();
        MedicalData da = data(a);
        MedicalData db = data(b);
        for (int k = 0; k < 40; k++) {
            step(da, params, k * INTERVAL);
            step(db, params, k * INTERVAL + 3);
        }
        assertEquals(a.getBloodMl(), b.getBloodMl());
        assertEquals(a.getHeartRate(), b.getHeartRate());
    }

    /** ns per player-tick: original global tick vs per-player tick, phase-0 and staggered. Prints; asserts nothing on time. */
    @Test
    void bench() {
        PhysiologyParams params = Fixtures.params();
        int serverTicks = 2000;
        for (int n : new int[] {1, 20, 100}) {
            MedicalData[] ps = new MedicalData[n];
            UUID[] ids = new UUID[n];
            for (int i = 0; i < n; i++) {
                ps[i] = data(woundedProfile());
                ids[i] = id(i);
            }
            long[] r = new long[3];
            for (int round = 0; round < 6; round++) {
                boolean measure = round >= 2;
                long t0 = System.nanoTime();
                int sink = 0;
                int counter = 0;
                for (int t = 0; t < serverTicks; t++) {
                    int interval = Math.max(1, MedicalConfig.updateIntervalTicks());
                    if (++counter < interval) {
                        continue;
                    }
                    counter = 0;
                    PhysiologyParams pp = MedicalConfig.toPhysiologyParams();
                    for (int i = 0; i < n; i++) {
                        step(ps[i], pp, t);
                        sink++;
                    }
                }
                long t1 = System.nanoTime();
                for (int t = 0; t < serverTicks; t++) {
                    for (int i = 0; i < n; i++) {
                        int interval = Math.max(1, MedicalConfig.updateIntervalTicks());
                        if (t % interval != 0) {
                            continue;
                        }
                        step(ps[i], MedicalConfig.toPhysiologyParams(), t);
                        sink++;
                    }
                }
                long t2 = System.nanoTime();
                for (int t = 0; t < serverTicks; t++) {
                    for (int i = 0; i < n; i++) {
                        int interval = Math.max(1, MedicalConfig.updateIntervalTicks());
                        if (!MedicalTick.due(t, ids[i], interval)) {
                            continue;
                        }
                        step(ps[i], MedicalConfig.toPhysiologyParams(), t);
                        sink++;
                    }
                }
                long t3 = System.nanoTime();
                if (measure) {
                    r[0] += t1 - t0;
                    r[1] += t2 - t1;
                    r[2] += t3 - t2;
                }
                if (sink == -1) {
                    throw new AssertionError();
                }
            }
            double d = 4.0 * serverTicks * n;
            System.out.printf("BENCH n=%d ns/player-servertick: global=%.1f perPlayerPhase0=%.1f perPlayerStaggered=%.1f%n",
                    n, r[0] / d, r[1] / d, r[2] / d);
        }
    }
}
