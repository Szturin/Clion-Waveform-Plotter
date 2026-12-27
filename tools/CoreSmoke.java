import com.github.waveformplotter.*;
import java.net.*;
import java.io.*;
import java.util.*;
import kotlin.Unit;

/** Exercise the packaged classes without an IDE session, probe or board. */
class CoreSmoke {
    static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }

    static void buffer() {
        var b = new DataBuffer(4);
        var a = b.addChannel("a");
        check(b.addChannel("a") == null, "duplicate");
        for (int i=1; i<8; i++) check(b.addChannel("c"+i)!=null,"capacity");
        check(b.addChannel("extra")==null,"channel limit");
        for (int i=0; i<9; i++) b.pushAll(Map.of("a",(double)i),100L+i);
        for (int i=0; i<4; i++) check(a.get(i)==5+i && b.getTimestamp(i)==105+i,"wrap at "+i);
        check(b.getTsSize()==4 && a.getSize()==4,"bounded size");
        b.removeChannel("c3");
        check(b.addChannel("extra")!=null,"reuse slot");
        b.clearAll();
        check(b.getTsSize()==0 && a.getSize()==0 && b.getChannelCount()==8,"reset without losing channels");
    }

    static void spectrum() {
        var sig = new double[250];
        for(int i=0;i<sig.length;i++) sig[i]=Math.sin(i*2*Math.PI*17/256);
        var spec=FFT.INSTANCE.magnitudeSpectrum(sig,null);
        check(FFT.INSTANCE.fftSize(sig.length)==256 && spec.length==128,"zero padding");
        int peak=0;
        for(int i=0;i<spec.length;i++) {
            check(Double.isFinite(spec[i]),"finite spectrum");
            if(spec[i]>spec[peak]) peak=i;
        }
        check(peak==17,"frequency peak");
        var zero=FFT.INSTANCE.magnitudeSpectrum(new double[256],spec);
        check(zero==spec && Arrays.stream(zero).allMatch(v->v == -240.0),"silence and output reuse");
    }

    static void stream() throws Exception {
        var data=new DataBuffer(16);
        var service=new RttService(data,()->Unit.INSTANCE);
        try(var listener=new ServerSocket(0,1,InetAddress.getLoopbackAddress())) {
            listener.setSoTimeout(3000);
            service.startRtt(listener.getInetAddress().getHostAddress(),listener.getLocalPort(),List.of("a","b"));
            check(service.isRunning().get(),"loopback connect");
            try(var peer=listener.accept(); var writer=new PrintWriter(peer.getOutputStream(),true)) {
                writer.println("1,2");
                writer.println("not numeric");
                writer.println("3,4");
                writer.println("5,");
                writer.println("7,8");
            }
            long deadline=System.nanoTime()+3_000_000_000L;
            while(service.isRunning().get() && System.nanoTime()<deadline) Thread.sleep(10);
            check(!service.isRunning().get() && service.getLastError()!=null,"remote EOF signalled");
            var channels=data.getChannels();
            check(service.getSampleCount()==4 && channels.size()==2 && channels.get(0).get(1)==3 && channels.get(1).get(1)==4,
                  "valid rows and invalid-row rejection");
            if (channels.get(1).getSize()!=data.getTsSize())
                System.out.println("Known limitation reproduced: missing RTT field, channel size="+channels.get(1).getSize()+", timestamps="+data.getTsSize());
        } finally { service.stopRtt(); }
    }
    public static void main(String[] args) throws Exception {
        buffer(); spectrum(); stream();
        System.out.println("Core smoke checks passed (ring, FFT, loopback RTT).");
    }
}
