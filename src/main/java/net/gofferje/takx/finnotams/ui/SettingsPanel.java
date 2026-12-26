package net.gofferje.takx.finnotams.ui;

import net.gofferje.takx.finnotams.FinNotamsConstants;
import net.gofferje.takx.finnotams.model.AppSettings;

import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingConstants;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;

/** Modal settings dialog content for FinNOTAM. */
public class SettingsPanel extends JPanel
{
    private final PluginCallbacks cb;
    private final JDialog dialog;

    private final JSpinner dynamicInterval;
    private final JSpinner notamInterval;
    private final JCheckBox showZones;
    private final JCheckBox showNotams;
    private final JCheckBox render3d;
    private final JCheckBox extrudeSurface;
    private final JCheckBox extrudeElevated;
    private final JCheckBox lowerCaps;
    private final JCheckBox outline3d;

    public SettingsPanel(PluginCallbacks cb, JDialog dialog)
    {
        this.cb = cb;
        this.dialog = dialog;
        AppSettings s = cb.settings();

        dynamicInterval = new JSpinner(new SpinnerNumberModel(
            Math.max(FinNotamsConstants.MIN_DYNAMIC_INTERVAL_SEC, s.dynamicIntervalSec),
            FinNotamsConstants.MIN_DYNAMIC_INTERVAL_SEC, 600, 10));
        notamInterval = new JSpinner(new SpinnerNumberModel(
            Math.max(FinNotamsConstants.MIN_NOTAM_INTERVAL_SEC, s.notamIntervalSec),
            FinNotamsConstants.MIN_NOTAM_INTERVAL_SEC, 600, 10));
        showZones = new JCheckBox("Show active zones (NOTAM/AUP/AIP SUP/dynamic) on map", s.showActiveZones);
        showNotams = new JCheckBox("Show EFIN NOTAM circles/lines on map", s.showNotams);
        render3d = new JCheckBox("Render altitude 3D (vertical extrusion + elevated cap)", s.renderAltitude3D);
        extrudeSurface = new JCheckBox("Extrude surface zones (base at surface/ground)", s.extrudeSurfaceZones);
        extrudeElevated = new JCheckBox("Extrude elevated zones down to ground (instead of floating cap)",
            s.extrudeElevatedToGround);
        lowerCaps = new JCheckBox("Show lower-limit caps (outline at lower limit)", s.showLowerCaps);
        outline3d = new JCheckBox("Show vertical corner lines (up to 16 per zone)", s.show3dOutline);

        setLayout(new BorderLayout());
        JPanel form = new JPanel(new GridBagLayout());
        form.setBorder(BorderFactory.createEmptyBorder(10, 12, 6, 12));
        GridBagConstraints gc = new GridBagConstraints();
        gc.insets = new Insets(3, 3, 3, 6);
        gc.anchor = GridBagConstraints.WEST;
        gc.gridx = 0;
        gc.gridy = 0;

        addHeader(form, gc, "Polling");
        addRow(form, gc, "Dynamic zones (s):", dynamicInterval,
            "AUP/UUP, active R/D and AIP SUP zones (minimum " + FinNotamsConstants.MIN_DYNAMIC_INTERVAL_SEC + " s)");
        addRow(form, gc, "NOTAMs (s):", notamInterval,
            "EFIN NOTAM feed (minimum " + FinNotamsConstants.MIN_NOTAM_INTERVAL_SEC + " s)");

        addHeader(form, gc, "Map content");
        addWide(form, gc, showZones);
        addWide(form, gc, showNotams);

        addHeader(form, gc, "3D altitude rendering");
        addWide(form, gc, render3d);
        addWide(form, gc, extrudeSurface);
        addWide(form, gc, extrudeElevated);
        addWide(form, gc, lowerCaps);
        addWide(form, gc, outline3d);

        JLabel note = new JLabel("<html>Note: elevated floating caps are approximate (FL values assume 1013.25 hPa). "
            + "Extrusion walls always run from terrain to the top level in TAKX.</html>");
        note.setFont(note.getFont().deriveFont(Font.PLAIN, 11f));
        gc.gridx = 0;
        gc.gridy++;
        gc.gridwidth = 2;
        gc.weightx = 1;
        gc.fill = GridBagConstraints.HORIZONTAL;
        form.add(note, gc);

        render3d.addActionListener(e -> update3dEnabled());

        JScrollPaneHolder scroll = new JScrollPaneHolder(form);
        add(scroll.wrap(), BorderLayout.CENTER);

        JPanel south = new JPanel(new BorderLayout());
        JPanel maint = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 4));
        JButton clearCache = new JButton("Reset cache");
        clearCache.setToolTipText("Clear cached static layers and retry failed limits");
        clearCache.addActionListener(e ->
        {
            cb.clearCachesRequested();
            cb.refreshRequested();
        });
        JButton retryLimits = new JButton("Retry failed limits");
        retryLimits.setToolTipText("Retry altitude limit lookups previously unresolved");
        retryLimits.addActionListener(e -> cb.retryLimitsRequested());
        maint.add(clearCache);
        maint.add(retryLimits);
        south.add(maint, BorderLayout.WEST);

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 4));
        JButton save = new JButton("Save");
        save.addActionListener(e ->
        {
            AppSettings cur = cb.settings().copy();
            cur.dynamicIntervalSec = (Integer) dynamicInterval.getValue();
            cur.notamIntervalSec = (Integer) notamInterval.getValue();
            cur.showActiveZones = showZones.isSelected();
            cur.showNotams = showNotams.isSelected();
            cur.renderAltitude3D = render3d.isSelected();
            cur.extrudeSurfaceZones = extrudeSurface.isSelected();
            cur.extrudeElevatedToGround = extrudeElevated.isSelected();
            cur.showLowerCaps = lowerCaps.isSelected();
            cur.show3dOutline = outline3d.isSelected();
            cur.normalize();
            cb.applySettings(cur, true);
            dialog.dispose();
        });
        JButton cancel = new JButton("Cancel");
        cancel.addActionListener(e -> dialog.dispose());
        buttons.add(save);
        buttons.add(cancel);
        south.add(buttons, BorderLayout.EAST);
        add(south, BorderLayout.SOUTH);
        update3dEnabled();
    }

    private void update3dEnabled()
    {
        boolean on = render3d.isSelected();
        extrudeSurface.setEnabled(on);
        extrudeElevated.setEnabled(on);
        lowerCaps.setEnabled(on);
        outline3d.setEnabled(on);
    }

    private static void addHeader(JPanel form, GridBagConstraints gc, String text)
    {
        JLabel label = new JLabel(text);
        label.setFont(label.getFont().deriveFont(Font.BOLD));
        gc.gridx = 0;
        gc.gridwidth = 2;
        gc.weightx = 1;
        gc.fill = GridBagConstraints.HORIZONTAL;
        if (gc.gridy > 0)
        {
            gc.insets = new Insets(10, 3, 2, 3);
        }
        form.add(label, gc);
        gc.gridy++;
        gc.insets = new Insets(3, 3, 3, 6);
    }

    private static void addRow(JPanel form, GridBagConstraints gc, String label, JSpinner spinner, String tooltip)
    {
        gc.gridx = 0;
        gc.gridwidth = 1;
        gc.weightx = 0;
        gc.fill = GridBagConstraints.NONE;
        form.add(new JLabel(label), gc);
        gc.gridx = 1;
        gc.weightx = 1;
        gc.fill = GridBagConstraints.HORIZONTAL;
        spinner.setToolTipText(tooltip);
        form.add(spinner, gc);
        gc.gridy++;
    }

    private static void addWide(JPanel form, GridBagConstraints gc, JCheckBox box)
    {
        gc.gridx = 0;
        gc.gridwidth = 2;
        gc.weightx = 1;
        gc.fill = GridBagConstraints.HORIZONTAL;
        form.add(box, gc);
        gc.gridy++;
    }

    /** Tiny helper keeping the import list clean for the scroll pane. */
    private static final class JScrollPaneHolder
    {
        private final javax.swing.JComponent content;

        JScrollPaneHolder(javax.swing.JComponent content)
        {
            this.content = content;
        }

        javax.swing.JComponent wrap()
        {
            javax.swing.JScrollPane scroll = new javax.swing.JScrollPane(content);
            scroll.setBorder(null);
            return scroll;
        }
    }
}
