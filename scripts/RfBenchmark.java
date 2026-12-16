import com.bykite.fieldlens.rfengine.*;
import java.lang.management.ManagementFactory;
import java.util.Arrays;
import java.util.Locale;

// Run as a Java 21 source file with the compiled debug classes and kotlin-stdlib on the classpath.
class RfBenchmark {
    private static volatile SimulationResult result;

    public static void main(String[] args) {
        var thread = ManagementFactory.getPlatformMXBean(com.sun.management.ThreadMXBean.class);
        for (int suite = 0; suite < 3; ++suite) {
            var preset = suite == 1 ? ArrayPreset.PA_8X8_28G : ArrayPreset.PA_4X4_5G8;
            boolean lesson = suite == 2;
            int thetaSteps = lesson ? 48 : 44;
            int phiSteps = 68;
            var cases = new SimulationParams[48];
            for (int i = 0; i < cases.length; i++) {
                cases[i] = lesson ? new SimulationParams(preset, 5.8f, (50 + i % 41) / 100f,
                    36, 20, WindowFunction.values()[i % 2], ScaleMode.LOG_DB, RenderStyle.SOLID_GLOW,
                    24f, null, null, true)
                    : new SimulationParams(preset, preset.getDefaultFreqGhz(), i % 3 == 0 ? 1.2f : 0.5f,
                    (i * 17 % 111) - 55, (i * 29 % 360) - 180, WindowFunction.values()[i % 4],
                    ScaleMode.LOG_DB, RenderStyle.SOLID_GLOW, 30f, null, null);
            }
            var times = new long[480];
            long bytes = 0;
            double checksum = 0;
            for (int i = -240; i < times.length; i++) {
                var params = cases[Math.floorMod(i, cases.length)];
                long allocated = thread.getCurrentThreadAllocatedBytes();
                long start = System.nanoTime();
                result = RfPhysicsEngine.INSTANCE.simulate(params, thetaSteps, phiSteps, 0.36f);
                long elapsed = System.nanoTime() - start;
                if (i < 0) continue;
                times[i] = elapsed;
                bytes += thread.getCurrentThreadAllocatedBytes() - allocated;
                checksum += result.getMetrics().getDirectivityDbi() + result.getMetrics().getPeakSidelobeDb();
                if (result.getMesh().getVertexCount() != (thetaSteps + 1) * (phiSteps + 1) || !Double.isFinite(checksum))
                    throw new AssertionError("Invalid simulation result");
            }
            Arrays.sort(times);
            System.out.printf(Locale.ROOT, "%s n=%d median=%.3fms p95=%.3fms allocated=%.1fKiB/op checksum=%.5f%n",
                lesson ? "LESSON" : preset, times.length, times[times.length / 2] / 1e6, times[times.length * 95 / 100 - 1] / 1e6,
                bytes / 1024.0 / times.length, checksum);
        }
    }
}
