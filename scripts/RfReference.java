import com.bykite.fieldlens.rfengine.*;
import java.util.Locale;

// CSV input to verify_reference.py. Run with the same classpath as RfBenchmark.java.
class RfReference {
    public static void main(String[] args) {
        System.out.println("n,window,spacing,theta,phi,lesson,x,y,z,d0,width,probe,outside");
        for (int n : new int[]{4,8})
            for (var w : WindowFunction.values())
                for (float d : new float[]{.50f,.67f,1.20f})
                    for (int[] scan : new int[][]{{0,0},{36,20},{-55,179}})
                        emit(n,w,d,scan[0],scan[1],false);
        for (var w : new WindowFunction[]{WindowFunction.UNIFORM,WindowFunction.CHEBYSHEV})
            for (int i = 50; i <= 90; ++i)
                emit(4,w,i/100f,36,20,true);
        for (float d : new float[]{.50f,1.20f})
            emit(4,WindowFunction.UNIFORM,d,18,25,false);
        emit(4,WindowFunction.CHEBYSHEV,.50f,18,25,false);
    }

    static void emit(int n, WindowFunction w, float d, int t, int p, boolean lesson) {
        var preset = n == 4 ? ArrayPreset.PA_4X4_5G8 : ArrayPreset.PA_8X8_28G;
        var params = new SimulationParams(preset,preset.getDefaultFreqGhz(),d,t,p,w,
            ScaleMode.LOG_DB,RenderStyle.SOLID_GLOW,24f,null,null,lesson);
        var result = RfPhysicsEngine.INSTANCE.simulate(params,lesson ? 48 : 44,68,.36f);
        var m = result.getMesh();
        var r = result.getLesson();
        System.out.printf(Locale.ROOT,"%d,%s,%.2f,%d,%d,%d,%.9f,%.9f,%.9f,%.6f,%.6f,%.6f,%.6f%n",
            n,w,d,t,p,lesson?1:0,m.getMainBeamDirX(),m.getMainBeamDirY(),m.getMainBeamDirZ(),
            result.getMetrics().getDirectivityDbi(), result.getMetrics().getHpbwEPlaneDeg(),
            lesson?r.getProbeDb():0f,lesson?r.getOutsideDb():0f);
    }
}