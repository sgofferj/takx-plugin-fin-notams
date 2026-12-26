package net.gofferje.takx.finnotams.ui;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;

/** First-run modal disclaimer. Confirmation is persisted in settings and never shown again. */
public final class DisclaimerDialog
{
    private static final Logger LOG = LoggerFactory.getLogger(DisclaimerDialog.class);

    public static final String TITLE = "FinNOTAM — Important Notice";

    public static final String AFFILIATION_NOTICE_TITLE = "PRIVATE OPEN SOURCE PROJECT";
    public static final String AFFILIATION_NOTICE_BODY =
        "This project is in no way affiliated with, endorsed by, or connected to "
        + "the Finnish Air Traffic Control (ANS Finland), Fintraffic or Traficom.";

    public static final String TEXT =
        "FinNOTAM displays airspace and NOTAM information from the Fintraffic Sky public API on the TAKX map.\n"
        + "\n"
        + "INFORMATIVE ONLY — NOT FOR OPERATIONAL USE\n"
        + "- FinNOTAM is a private open source project and is in no way affiliated with, endorsed by or\n"
        + "  connected to the Finnish Air Traffic Control (ANS Finland), Fintraffic or Traficom, nor with\n"
        + "  the Finnish Defence Forces.\n"
        + "- This plugin is an unofficial client of the Fintraffic Sky API.\n"
        + "- Data may be delayed, incomplete or incorrect. Do not use it for flight planning, navigation, drone\n"
        + "  operations or any operational or safety-critical decision.\n"
        + "- Always verify against official sources:\n"
        + "    * AIS Finland PIB / NOTAM: https://www.ais.fi\n"
        + "    * AUP/UUP (airspace use plan): https://www.ais.fi/en/airspace-use-plan-aup\n"
        + "    * Traficom Notices to Mariners: https://www.traficom.fi\n"
        + "    * Droneinfo (UAS zones): https://www.droneinfo.fi\n"
        + "\n"
        + "ALTITUDE AND 3D DISPLAY\n"
        + "- FL values are converted as FL x 100 ft x 0.3048 m at standard pressure 1013.25 hPa. This is a pressure\n"
        + "  altitude, not true altitude above mean sea level.\n"
        + "- 3D shapes, extrusion walls and floating caps are approximate visual aids only. TAKX extrusion walls\n"
        + "  always extend from the terrain up to the upper limit.\n"
        + "- Where no vertical limits are published or a lookup fails, zones are shown flat.\n"
        + "\n"
        + "By continuing you acknowledge that this plugin is provided as-is, without warranty, and that you remain\n"
        + "responsible for verifying all information with the official sources.";

    private DisclaimerDialog()
    {
    }

    /** Shows an application-modal disclaimer on the EDT and returns true if acknowledged. */
    public static boolean showAndConfirm()
    {
        // Deliberately unowned: an owner captured while TAKX is still restoring its UI can be
        // disposed during startup, which would also dispose this dialog immediately.
        JDialog dialog = new JDialog((java.awt.Frame) null, TITLE, true);
        final boolean[] confirmed = {false};
        dialog.addWindowListener(new WindowAdapter()
        {
            @Override
            public void windowOpened(WindowEvent e)
            {
                LOG.info("Disclaimer dialog opened");
            }

            @Override
            public void windowClosing(WindowEvent e)
            {
                LOG.info("Disclaimer dialog closed without confirmation");
            }

            @Override
            public void windowClosed(WindowEvent e)
            {
                LOG.info("Disclaimer dialog window closed (confirmed={})", confirmed[0]);
            }
        });

        JLabel notice = new JLabel(
            "<html><div style='text-align:center;'>"
                + "<span style='font-size:16pt; font-weight:bold;'>" + AFFILIATION_NOTICE_TITLE + "</span><br>"
                + "<span style='font-size:11pt; font-weight:bold;'>"
                + "NOT AFFILIATED WITH THE FINNISH AIR TRAFFIC CONTROL (ANS FINLAND), FINTRAFFIC OR TRAFICOM"
                + "</span><br>"
                + "<span style='font-size:10pt;'>"
                + "This is an independent private open source project. It is in no way affiliated with, "
                + "endorsed by or connected to the Finnish Air Traffic Control (ANS Finland), Fintraffic "
                + "or Traficom."
                + "</span></div></html>",
            SwingConstants.CENTER);
        notice.setOpaque(true);
        notice.setBackground(new Color(122, 24, 24));
        notice.setForeground(Color.WHITE);
        notice.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createEmptyBorder(10, 12, 10, 12),
            BorderFactory.createLineBorder(new Color(230, 80, 80), 2)));

        JTextArea text = new JTextArea(TEXT);
        text.setEditable(false);
        text.setLineWrap(true);
        text.setWrapStyleWord(true);
        text.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        text.setCaretPosition(0);
        JScrollPane scroll = new JScrollPane(text);
        scroll.setPreferredSize(new Dimension(760, 400));

        JCheckBox ack = new JCheckBox("I understand that FinNOTAM is informative only and not for operational use.");
        JButton ok = new JButton("Continue");
        ok.setEnabled(false);
        ack.addActionListener(e -> ok.setEnabled(ack.isSelected()));
        ok.addActionListener(e ->
        {
            confirmed[0] = true;
            dialog.dispose();
        });
        JButton cancel = new JButton("Cancel");
        cancel.addActionListener(e -> dialog.dispose());

        JPanel south = new JPanel(new BorderLayout());
        south.setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));
        south.add(ack, BorderLayout.CENTER);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        buttons.add(ok);
        buttons.add(cancel);
        south.add(buttons, BorderLayout.SOUTH);

        dialog.setLayout(new BorderLayout());
        dialog.add(notice, BorderLayout.NORTH);
        dialog.add(scroll, BorderLayout.CENTER);
        dialog.add(south, BorderLayout.SOUTH);
        dialog.pack();
        dialog.setLocationRelativeTo(null);
        dialog.setAlwaysOnTop(true);
        dialog.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
        SwingUtilities.invokeLater(() ->
        {
            dialog.toFront();
            dialog.requestFocus();
        });
        dialog.setVisible(true);
        dialog.dispose();
        return confirmed[0];
    }
}
