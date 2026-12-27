import com.github.waveformplotter.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.*;
import javax.imageio.ImageIO;
import javax.swing.*;

// Run on the sandbox plugin classpath. Pass a directory to capture the two tabs in each language.
class SettingsSmoke {
    static void check(boolean ok) { if (!ok) throw new AssertionError(); }
    static void layout(Container c) {
        c.doLayout();
        for (var child : c.getComponents()) if (child instanceof Container cc) layout(cc);
    }
    static void exercise(Locale locale, Path out) throws Exception {
        WaveformMessages.INSTANCE.setLocale(locale);
        var state = new WaveformConfigService.State();
        var form = new WaveformSettingsForm(state);
        var tabs = form.getTabs();
        check(tabs.getTitleAt(0).equals(locale.getLanguage().equals("zh") ? "连接" : "Connection"));
        var conn = (JPanel)tabs.getComponentAt(0);
        var port = Arrays.stream(conn.getComponents()).filter(JSpinner.class::isInstance).map(JSpinner.class::cast).findFirst().orElseThrow();
        check(((JSpinner.NumberEditor)port.getEditor()).getTextField().getText().equals("4444"));
        var fields = Arrays.stream(conn.getComponents()).filter(JTextField.class::isInstance).map(JTextField.class::cast).toList();
        var auto = Arrays.stream(conn.getComponents()).filter(JCheckBox.class::isInstance).map(JCheckBox.class::cast).findFirst().orElseThrow();
        check(form.checkInputs() == null);
        fields.get(0).setText("0x20000000");
        check(form.checkInputs().getField() == fields.get(1));
        fields.get(1).setText("0");
        check(form.checkInputs().getField() == fields.get(1));
        fields.get(1).setText("0x8000");
        fields.get(0).setText("invalid");
        check(form.checkInputs().getField() == fields.get(0));
        auto.doClick(0);
        check(!fields.get(0).isEnabled() && form.checkInputs() == null);
        auto.doClick(0);
        fields.get(0).setText("0x20000000");
        check(form.checkInputs() == null && state.getRttRamStart().isEmpty());
        form.applyTo(state);
        check(state.getRttRamStart().equals("0x20000000") && state.getRttRamSize().equals("0x8000"));
        if (out == null) return;
        Files.createDirectories(out);
        form.setSize(480, 335);
        for (int n=0; n<2; n++) {
            tabs.setSelectedIndex(n);
            layout(form);
            var img = new BufferedImage(form.getWidth(), form.getHeight(), BufferedImage.TYPE_INT_RGB);
            var g = img.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            form.printAll(g);
            g.dispose();
            ImageIO.write(img,"png",out.resolve(locale.getLanguage()+"-"+n+".png").toFile());
        }
    }
    public static void main(String[] args) throws Exception {
        if (System.getProperty("preview.laf") != null) UIManager.setLookAndFeel(System.getProperty("preview.laf"));
        SwingUtilities.invokeAndWait(()->{
            try {
                for (var l : new Locale[]{Locale.ENGLISH,Locale.SIMPLIFIED_CHINESE}) exercise(l,args.length==0?null:Path.of(args[0]));
                exercise(Locale.FRENCH,null);
            } catch (Exception ex) { throw new RuntimeException(ex); }
        });
        System.out.println("Settings smoke checks passed (en, zh)");
    }
}
