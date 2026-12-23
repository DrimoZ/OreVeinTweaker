package dev.drimoz.oreveintweaker;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VeinMathTest {
    private static final VeinShape MASS = VeinShape.MASS;

    /** Vein blocks per block of rock, in vanilla copper's: what `size` x `frequency` promises. */
    private static double volume(VeinMath.Body b) {
        return VeinMath.half(0.4 - b.shift()) * b.filled() / (VeinMath.half(0.4) * VeinMath.VANILLA_FILL_WITH_HOLES);
    }

    private static VeinShape shape(double fill, double hollow, double holes) {
        return new VeinShape("t", 1, 1, 1, 1, fill, hollow, holes, 20);
    }

    @Test
    void vanillaIsUntouched() {
        VeinMath.Body b = VeinMath.body(VeinShape.RIBBON, 1, 1);
        assertEquals(0, b.shift(), 1e-12);
        assertEquals(0, b.outer());
        assertEquals(Double.NEGATIVE_INFINITY, b.inner());
        assertEquals(0.7F, b.keep());
        assertEquals(1, b.zoneScale());
    }

    @Test
    void volumeIsSizeTimesFrequency() {
        for (VeinShape s : new VeinShape[]{VeinShape.RIBBON, MASS, shape(0.3, 0, 0.3), shape(0.3, 0.5, 0), shape(1, 0, 0.3)}) {
            for (double size : new double[]{1, 3, 4.5, 5, 10, 20, 60, 120}) {
                assertEquals(size, volume(VeinMath.body(s, size, 1)), size * 0.03, s + " size " + size);
            }
        }
        assertEquals(20, volume(VeinMath.body(VeinShape.RIBBON, 0.5, 40)), 0.6);
    }

    @Test
    void tooMuchIsAllTheRockNotAnError() {
        VeinMath.Body b = VeinMath.body(VeinShape.RIBBON, 4.5, 100);
        assertTrue(b.full());
        assertTrue(VeinMath.half(0.4 - b.shift()) > 0.999);
        assertFalse(VeinMath.body(VeinShape.RIBBON, 20, 1).full());
    }

    @Test
    void bigVeinsStaySeparate() {
        assertTrue(0.4 - VeinMath.body(VeinShape.RIBBON, 20, 1).shift() > 0.19);
    }

    @Test
    void coreHoldsItsShare() {
        VeinMath.Body b = VeinMath.body(shape(0.3, 0.5, 0), 5, 1);
        double limit = VeinMath.coreLimit(b, 0.4), in = VeinMath.filledAt(b.inner() + 0.08), out = VeinMath.filledAt(b.outer() + 0.08);
        assertEquals(0.4, (VeinMath.filledAt(limit + 0.08) - in) / (out - in), 0.001);
        VeinMath.Body solid = VeinMath.body(MASS, 3, 1);
        double t = VeinMath.coreLimit(solid, 0.4) - solid.shift();
        assertEquals(0.4, VeinMath.half(t) / VeinMath.half(0.4 - solid.shift()), 0.001);
    }

    @Test
    void fillTableInverts() {
        for (double r = 0.02; r < 1; r += 0.03) assertEquals(r, VeinMath.radiusFor(VeinMath.filledAt(r)), 1e-9);
    }
}
