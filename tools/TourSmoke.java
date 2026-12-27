import com.github.waveformplotter.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.Locale;
import javax.imageio.ImageIO;
import javax.swing.*;

class TourSmoke extends ScopeWorkspace {
    static void layout(Container p) {
        p.doLayout();
        for (Component c : p.getComponents()) if (c instanceof Container child) layout(child);
    }
    static <T extends Component> T find(Container root, Class<T> type, java.util.function.Predicate<T> matches) {
        for (Component c : root.getComponents()) {
            if (type.isInstance(c) && matches.test(type.cast(c))) return type.cast(c);
            if (c instanceof Container nested) {
                T match = find(nested, type, matches);
                if (match != null) return match;
            }
        }
        return null;
    }
    static void check(boolean ok, String check) { if (!ok) throw new AssertionError(check); }
    void exercise(int width, int height, Path out) throws Exception {
        setSize(width,height);
        getDataBuffer().addChannel("real.sensor");
        getDataBuffer().pushAll(java.util.Map.of("real.sensor",7.0),123L);
        var realVersion = getDataBuffer().getVersion();
        layout(this);
        startTour();
        var demo = find(this,TourDemoWorkspace.class,x->true);
        var tour = find(demo, ScopeTour.class, x->true);
        var input = find(demo,JTextField.class,f->"motor.error".equals(f.getText()));
        var source = find(demo,JComboBox.class,c->"Telnet".equals(c.getSelectedItem()));
        var canvas = find(demo,PlotCanvas.class,c->true);
        var record = find(demo,JButton.class,b->b.getText().equals(tr("scope.record")));
        var live = find(demo,JButton.class,b->b.getText().equals(tr("scope.live")));
        var names = new String[]{"variable","source","record","live","fft","settings"};
        for (int step=0; step<names.length; step++) {
            layout(this);
            tour.ensureTargetVisible();
            layout(this);
            check(names[step].equals(tour.getCurrent()), "step " + step);
            var t = switch(step) {
                case 0 -> input; case 1 -> source;
                case 2 -> record; case 3 -> live;
                case 4 -> find(demo,JToggleButton.class,b->"FFT".equals(b.getText()));
                default -> find(demo,JButton.class,b->tr("scope.settings").equals(b.getToolTipText()));
            };
            var point = SwingUtilities.convertPoint(t,t.getWidth()/2,t.getHeight()/2,tour);
            check(tour.getBounds().contains(point) && !tour.contains(point.x,point.y), "clickable spotlight " + step + " at " + point);
            check(canvas.getDisplayMode()==(step>=4?com.github.waveformplotter.DisplayMode.FFT:com.github.waveformplotter.DisplayMode.TIME),"demo domain");
            if (out!=null) for (int frame=0;frame<12;frame++) {
                if (step!=3) demo.sample(15);
                var img = new BufferedImage(width,height,BufferedImage.TYPE_INT_RGB);
                var g = img.createGraphics();
                g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                printAll(g);
                g.dispose();
                ImageIO.write(img,"png",out.resolve(String.format("%02d-%02d.png",step,frame)).toFile());
            }
            var next = find(tour,JButton.class,b->b.getText().equals(WaveformMessages.INSTANCE.text(stepKey(tour),new Object[0])));
            if (step==0) {
                input.postActionEvent();
            } else if (step==1) source.setSelectedItem("RTT");
            else if (step==2) record.doClick(0);
            else if (step==3) live.doClick(0);
            else if (step==4) ((JToggleButton)t).doClick(0);
            else next.doClick(0);
        }
        check(!tour.isVisible(),"finish");
        check(find(this,TourDemoWorkspace.class,x->true)==null,"removed demo");
        check(getDataBuffer().getVersion()==realVersion && getDataBuffer().getChannelCount()==1 && getDataBuffer().getChannels().get(0).get(0)==7.0,"real data untouched");
        check(getDataSourceCombo().getSelectedItem().equals("Telnet") && getPlotCanvas().getDisplayMode()==com.github.waveformplotter.DisplayMode.TIME,"real controls untouched");
        startTour();
        var replay = find(find(this,TourDemoWorkspace.class,x->true),ScopeTour.class,x->true);
        find(replay,JButton.class,b->b.getText().equals(tr("tour.skip"))).doClick(0);
        check(!replay.isVisible(),"skip");
        getPlotCanvas().dispose();
    }
    static String tr(String key) {return WaveformMessages.INSTANCE.text(key,new Object[0]);}
    static void waitForTicks() {
        var loop=Toolkit.getDefaultToolkit().getSystemEventQueue().createSecondaryLoop();
        var timeout=new Timer(260,e->loop.exit());
        timeout.setRepeats(false);
        timeout.start();
        loop.enter();
    }
    static void testClock() {
        var demo=new TourDemoWorkspace();
        var reading=find(demo,JLabel.class,l->l.getText()!=null && l.getText().matches("-?[0-9]+[.][0-9]{3}"));
        int[] changes={0};
        reading.addPropertyChangeListener("text",e->changes[0]++);
        demo.addNotify();
        waitForTicks();
        check(changes[0]>0,"visible simulator advances on the Swing timer");
        demo.removeNotify();
        int stopped=changes[0];
        waitForTicks();
        check(changes[0]==stopped,"hidden simulator stops sampling");
        demo.stop();
    }
    static String stepKey(ScopeTour t) { return "settings".equals(t.getCurrent())?"tour.finish":"tour.next"; }
    public static void main(String[] args) throws Exception {
        if (System.getProperty("preview.laf") != null) UIManager.setLookAndFeel(System.getProperty("preview.laf"));
        Path out = args.length==0?null:Files.createDirectories(Path.of(args[0]));
        SwingUtilities.invokeAndWait(()->{try {
            WaveformMessages.INSTANCE.setLocale(Locale.SIMPLIFIED_CHINESE);
            new TourSmoke().exercise(840,340,out);
            WaveformMessages.INSTANCE.setLocale(Locale.ENGLISH);
            new TourSmoke().exercise(445,220,null);
            testClock();
        } catch(Exception e){ throw new RuntimeException(e); }});
        System.out.println("Tour steps, target hit tests, replay and skip passed");
        System.exit(0);
    }
}
