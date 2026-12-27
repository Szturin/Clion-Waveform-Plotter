import com.github.waveformplotter.*;
import java.awt.*;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.Locale;
import java.util.Map;
import javax.imageio.ImageIO;
import javax.swing.*;
import kotlin.Unit;

class TypographySmoke extends ScopeWorkspace {
    final JLabel reading = new JLabel("-0.128");
    static void layoutTree(Container p) {
        p.doLayout();
        for (Component c : p.getComponents()) if (c instanceof Container child) layoutTree(child);
    }
    void run(Path preview) throws Exception {
        WaveformMessages.INSTANCE.setLocale(Locale.SIMPLIFIED_CHINESE);
        var buf = getDataBuffer();
        var channel = buf.addChannel("motor.speed");
        addChannelRow(new JCheckBox("motor.speed", true),reading,channel.getColor(),()->Unit.INSTANCE);
        for(int i=0;i<350;i++) buf.pushAll(Map.of("motor.speed",Math.sin(i*0.052)),1000000000L+i*4000000L);
        reading.setText(String.format(Locale.ROOT, "%.3f",channel.get(channel.getSize()-1)));
        var plot = getPlotCanvas();
        plot.setSampleRateHz(250);
        plot.setOnStatusUpdate((n,range)->{getStatusLabel().setText(n+" 点   |   "+range); return Unit.INSTANCE;});
        try {
            for(int size : new int[]{8,12,14,20}) {
                plot.setFontSize(size);
                updateDataFonts();
                if (!reading.getFont().isBold() || reading.getFont().getSize()!=size || getStatusLabel().getFont().getSize()!=size)
                    throw new AssertionError("Readout size "+size);
                for(var mode : com.github.waveformplotter.DisplayMode.values()) {
                    selectMode(mode);
                    for(int width : new int[]{465,960}) {
                        setSize(width,360);
                        layoutTree(this);
                        if (reading.getWidth()<reading.getFontMetrics(reading.getFont()).stringWidth(reading.getText()))
                            throw new AssertionError("Clipped reading");
                        plot.dispatchEvent(new MouseEvent(plot,MouseEvent.MOUSE_MOVED,0,0,plot.getWidth()/2,90,0,false));
                        var img=new BufferedImage(width,360,BufferedImage.TYPE_INT_RGB);
                        var g=img.createGraphics();
                        printAll(g);
                        g.dispose();
                        if(preview!=null && size==14 && width==960 && mode==com.github.waveformplotter.DisplayMode.TIME)
                            ImageIO.write(img,"png",preview.toFile());
                    }
                }
            }
        } finally {plot.dispose();}
    }
    public static void main(String[] args) throws Exception {
        WaveformMessages.INSTANCE.setLocale(Locale.SIMPLIFIED_CHINESE);
        if(System.getProperty("preview.laf")!=null) UIManager.setLookAndFeel(System.getProperty("preview.laf"));
        SwingUtilities.invokeAndWait(()->{try {new TypographySmoke().run(args.length==0?null:Path.of(args[0]));} catch(Exception e){throw new RuntimeException(e);}});
        System.out.println("Readout sizes, channel bounds and time/FFT rendering passed.");
    }
}
