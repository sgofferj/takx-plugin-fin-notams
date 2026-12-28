package net.gofferje.takx.finnotams.ui;

import net.gofferje.takx.finnotams.format.AirspaceDisplay;
import net.gofferje.takx.finnotams.format.NaturalOrder;
import net.gofferje.takx.finnotams.format.AltitudeDisplay;
import net.gofferje.takx.finnotams.format.TimeDisplay;
import net.gofferje.takx.finnotams.model.AirspaceLayer;
import net.gofferje.takx.finnotams.model.AppSettings;
import net.gofferje.takx.finnotams.model.EndpointStatus;
import net.gofferje.takx.finnotams.model.Notam;
import net.gofferje.takx.finnotams.model.SkyMetadata;
import net.gofferje.takx.finnotams.model.Snapshot;
import net.gofferje.takx.finnotams.model.VerticalLimits;
import net.gofferje.takx.finnotams.model.Zone;
import net.gofferje.takx.finnotams.render.ShapePlanBuilder;
import net.gofferje.takx.finnotams.service.ActiveZoneListBuilder;
import net.gofferje.takx.finnotams.service.PollingCoordinator;

import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.JTree;
import javax.swing.RowSorter;
import javax.swing.SortOrder;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.TableRowSorter;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreeCellRenderer;
import javax.swing.tree.TreePath;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Window;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/** Main FinNOTAM dock panel: layer tree, active zones, NOTAMs and status. */
public class FinNotamsPanel extends JPanel
{
    private static final String DISCLAIMER_FOOTER =
        "Verify against official sources: AIS Finland ais.fi, AUP/UUP, Traficom NtM, Droneinfo.";

    private final PluginCallbacks cb;

    private final JLabel statusLabel = new JLabel("Starting…");
    private final JLabel countsLabel = new JLabel(" ");
    private JTree layerTree;
    private final DefaultMutableTreeNode rootNode = new DefaultMutableTreeNode("Layers");
    private final DefaultTreeModel treeModel = new DefaultTreeModel(rootNode);
    private String layerSignature = "";

    private final ZoneTableModel zoneModel;
    private JTable zoneTable;
    private final JTextField zoneFilter = new JTextField();
    private final JTextArea zoneDetail = new JTextArea(6, 30);

    private final NotamTableModel notamModel;
    private JTable notamTable;
    private final JTextField notamFilter = new JTextField();
    private final JTextArea notamDetail = new JTextArea(9, 30);

    private final Timer statusTimer;
    private volatile Snapshot snapshot = Snapshot.empty();
    private volatile int zoneRowCount;

    public FinNotamsPanel(PluginCallbacks cb)
    {
        this.cb = cb;
        this.zoneModel = new ZoneTableModel(cb);
        this.notamModel = new NotamTableModel(cb);
        setLayout(new BorderLayout());

        // Header
        JPanel header = new JPanel();
        header.setLayout(new BoxLayout(header, BoxLayout.Y_AXIS));
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
        JButton refresh = new JButton("Refresh");
        refresh.setToolTipText("Fetch active zones and NOTAMs now");
        refresh.addActionListener(e -> cb.refreshRequested());
        JButton settings = new JButton("Settings");
        settings.addActionListener(e -> openSettingsDialog());
        buttons.add(refresh);
        buttons.add(settings);
        header.add(buttons);

        JPanel statusRow = new JPanel(new BorderLayout());
        statusRow.setBorder(BorderFactory.createEmptyBorder(0, 6, 0, 6));
        statusRow.add(statusLabel, BorderLayout.CENTER);
        header.add(statusRow);
        JPanel countsRow = new JPanel(new BorderLayout());
        countsRow.setBorder(BorderFactory.createEmptyBorder(0, 6, 2, 6));
        countsLabel.setFont(countsLabel.getFont().deriveFont(Font.PLAIN, 11f));
        countsRow.add(countsLabel, BorderLayout.CENTER);
        header.add(countsRow);
        add(header, BorderLayout.NORTH);

        // Tabs
        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("Layers", buildLayersTab());
        tabs.addTab("Active zones", buildZonesTab());
        tabs.addTab("NOTAMs", buildNotamsTab());
        AppSettings s = cb.settings();
        if (s != null && s.selectedTab >= 0 && s.selectedTab < tabs.getTabCount())
        {
            tabs.setSelectedIndex(s.selectedTab);
        }
        tabs.addChangeListener(e ->
        {
            int idx = tabs.getSelectedIndex();
            AppSettings cur = cb.settings().copy();
            if (cur.selectedTab != idx)
            {
                cur.selectedTab = idx;
                cb.applySettings(cur, false);
            }
        });
        add(tabs, BorderLayout.CENTER);

        // Footer
        JLabel footer = new JLabel(DISCLAIMER_FOOTER);
        footer.setFont(footer.getFont().deriveFont(Font.PLAIN, 10f));
        footer.setBorder(BorderFactory.createEmptyBorder(2, 6, 4, 6));
        add(footer, BorderLayout.SOUTH);

        statusTimer = new Timer(1000, e -> updateStatus());
        statusTimer.start();
        updateStatus();
    }

    // ------------------------------------------------------------------ layout builders

    private JPanel buildLayersTab()
    {
        layerTree = new JTree(treeModel);
        layerTree.setRootVisible(false);
        layerTree.setShowsRootHandles(true);
        layerTree.setCellRenderer(new CheckBoxRenderer());
        layerTree.setRowHeight(22);
        layerTree.addMouseListener(new MouseAdapter()
        {
            @Override
            public void mouseClicked(MouseEvent e)
            {
                TreePath path = layerTree.getPathForLocation(e.getX(), e.getY());
                if (path == null)
                {
                    return;
                }
                Object last = ((DefaultMutableTreeNode) path.getLastPathComponent()).getUserObject();
                if (last instanceof LayerNode node)
                {
                    toggleLayer(node.layer.id());
                }
                else if (last instanceof ActiveLayerNode node)
                {
                    toggleLayer(node.layerId());
                }
                else if (last instanceof NotamNode)
                {
                    toggleNotams();
                }
            }
        });

        JButton defaults = new JButton("Reset to defaults");
        defaults.setToolTipText("Default visible: R, D, P, UAS sub-layers and dynamic/active airspace layers");
        defaults.addActionListener(e ->
        {
            AppSettings cur = cb.settings().copy();
            cur.layerVisibility.clear();
            cb.applySettings(cur, false);
            layerTree.repaint();
            updateLayerRendererState();
        });
        JPanel hint = new JPanel(new BorderLayout());
        hint.setBorder(BorderFactory.createEmptyBorder(2, 6, 4, 6));
        JLabel hintLabel = new JLabel("<html>Checked layers are shown on the map. "
            + "Default: <b>R</b>, <b>D</b>, <b>P</b>, <b>UAS</b> sub-layers and dynamic active zones "
            + "(TRA/TSA/CBA/FBZ, temporary restricted/danger/other, NOTAM/AUP R/D/P). "
            + "Use the NOTAMs row to toggle NOTAM circles.</html>");
        hintLabel.setFont(hintLabel.getFont().deriveFont(Font.PLAIN, 11f));
        hint.add(hintLabel, BorderLayout.CENTER);
        hint.add(defaults, BorderLayout.EAST);

        JPanel p = new JPanel(new BorderLayout());
        p.add(new JScrollPane(layerTree), BorderLayout.CENTER);
        p.add(hint, BorderLayout.SOUTH);
        return p;
    }

    private JPanel buildZonesTab()
    {
        zoneTable = new JTable(zoneModel)
        {
            @Override
            public String getToolTipText(MouseEvent e)
            {
                return tableToolTip(this, e, 3, zoneModel);
            }
        };
        configureTable(zoneTable);
        zoneTable.getRowSorter().setSortKeys(List.of(new RowSorter.SortKey(0, SortOrder.ASCENDING)));
        zoneTable.getSelectionModel().addListSelectionListener(e ->
        {
            if (!e.getValueIsAdjusting())
            {
                updateZoneDetail();
                selectSelectedZoneOnMap();
            }
        });
        zoneFilter.setToolTipText("Filter zones by designator, type, source or limits");
        zoneFilter.getDocument().addDocumentListener(new DocumentListener()
        {
            @Override
            public void insertUpdate(DocumentEvent e)
            {
                zoneModel.setFilter(zoneFilter.getText());
            }

            @Override
            public void removeUpdate(DocumentEvent e)
            {
                zoneModel.setFilter(zoneFilter.getText());
            }

            @Override
            public void changedUpdate(DocumentEvent e)
            {
                zoneModel.setFilter(zoneFilter.getText());
            }
        });
        JButton go = new JButton("Go to");
        go.addActionListener(e -> goToSelectedZone());
        zoneDetail.setEditable(false);
        zoneDetail.setLineWrap(true);
        zoneDetail.setWrapStyleWord(true);
        zoneDetail.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));

        JPanel detailPanel = new JPanel(new BorderLayout());
        detailPanel.add(new JScrollPane(zoneDetail), BorderLayout.CENTER);
        JPanel btnRow = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 2));
        btnRow.add(go);
        detailPanel.add(btnRow, BorderLayout.SOUTH);

        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT,
            new JScrollPane(zoneTable), detailPanel);
        split.setResizeWeight(0.68);
        split.setContinuousLayout(true);

        JPanel filterRow = new JPanel(new BorderLayout(4, 0));
        filterRow.setBorder(BorderFactory.createEmptyBorder(4, 4, 2, 4));
        filterRow.add(new JLabel("Filter:"), BorderLayout.WEST);
        filterRow.add(zoneFilter, BorderLayout.CENTER);

        JPanel p = new JPanel(new BorderLayout());
        p.add(filterRow, BorderLayout.NORTH);
        p.add(split, BorderLayout.CENTER);
        return p;
    }

    private JPanel buildNotamsTab()
    {
        notamTable = new JTable(notamModel)
        {
            @Override
            public String getToolTipText(MouseEvent e)
            {
                return tableToolTip(this, e, 4, notamModel);
            }
        };
        configureTable(notamTable);
        notamTable.getSelectionModel().addListSelectionListener(e ->
        {
            if (!e.getValueIsAdjusting())
            {
                updateNotamDetail();
                selectSelectedNotamOnMap();
            }
        });
        notamFilter.setToolTipText("Filter NOTAMs by number, Q-code, text or limits");
        notamFilter.getDocument().addDocumentListener(new DocumentListener()
        {
            @Override
            public void insertUpdate(DocumentEvent e)
            {
                notamModel.setFilter(notamFilter.getText());
            }

            @Override
            public void removeUpdate(DocumentEvent e)
            {
                notamModel.setFilter(notamFilter.getText());
            }

            @Override
            public void changedUpdate(DocumentEvent e)
            {
                notamModel.setFilter(notamFilter.getText());
            }
        });
        JButton go = new JButton("Go to");
        go.addActionListener(e -> goToSelectedNotam());
        notamDetail.setEditable(false);
        notamDetail.setLineWrap(true);
        notamDetail.setWrapStyleWord(true);
        notamDetail.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));

        JPanel detailPanel = new JPanel(new BorderLayout());
        detailPanel.add(new JScrollPane(notamDetail), BorderLayout.CENTER);
        JPanel btnRow = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 2));
        btnRow.add(go);
        detailPanel.add(btnRow, BorderLayout.SOUTH);

        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT,
            new JScrollPane(notamTable), detailPanel);
        split.setResizeWeight(0.55);
        split.setContinuousLayout(true);

        JPanel filterRow = new JPanel(new BorderLayout(4, 0));
        filterRow.setBorder(BorderFactory.createEmptyBorder(4, 4, 2, 4));
        filterRow.add(new JLabel("Filter:"), BorderLayout.WEST);
        filterRow.add(notamFilter, BorderLayout.CENTER);

        JPanel p = new JPanel(new BorderLayout());
        p.add(filterRow, BorderLayout.NORTH);
        p.add(split, BorderLayout.CENTER);
        return p;
    }

    private static void configureTable(JTable table)
    {
        table.setFillsViewportHeight(true);
        table.setRowHeight(22);
        table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        TableRowSorter<AbstractTableModel> sorter =
            new TableRowSorter<>((AbstractTableModel) table.getModel());
        Comparator<Object> natural = (a, b) -> NaturalOrder.INSTANCE.compare(
            a == null ? null : a.toString(), b == null ? null : b.toString());
        for (int col = 0; col < table.getColumnCount(); col++)
        {
            sorter.setComparator(col, natural);
        }
        sorter.setSortsOnUpdates(true);
        table.setRowSorter(sorter);
        table.setDefaultRenderer(Object.class, new DefaultTableCellRenderer()
        {
            @Override
            public Component getTableCellRendererComponent(JTable t, Object value, boolean isSelected,
                                                           boolean hasFocus, int row, int column)
            {
                Component c = super.getTableCellRendererComponent(t, value, isSelected, hasFocus, row, column);
                if (c instanceof JLabel label && value != null)
                {
                    label.setToolTipText(value.toString());
                }
                return c;
            }
        });
    }

    private static String tableToolTip(JTable table, MouseEvent e, int limitsColumn, AbstractTableModel model)
    {
        int row = table.rowAtPoint(e.getPoint());
        int col = table.columnAtPoint(e.getPoint());
        if (row < 0 || col < 0)
        {
            return null;
        }
        int modelRow = table.convertRowIndexToModel(row);
        int modelCol = table.convertColumnIndexToModel(col);
        Object value = model.getValueAt(modelRow, modelCol);
        return value == null ? null : value.toString();
    }

    // ------------------------------------------------------------------ snapshot updates

    /** Called on the EDT with a new data snapshot. */
    public void updateSnapshot(Snapshot newSnapshot)
    {
        this.snapshot = newSnapshot == null ? Snapshot.empty() : newSnapshot;
        updateLayerTree(this.snapshot);
        refreshZoneRows();
        notamModel.setNotams(this.snapshot.notams());
        updateZoneDetail();
        updateNotamDetail();
        updateStatus();
    }

    private void updateLayerTree(Snapshot snap)
    {
        Map<Integer, Integer> activeCounts = activeCountsByLayer(snap);
        StringBuilder sig = new StringBuilder();
        for (AirspaceLayer l : snap.layers().values())
        {
            sig.append(l.id()).append(':').append(l.zoneName()).append(':')
                .append(l.features().size()).append(':')
                .append(activeCounts.getOrDefault(l.id(), 0)).append(';');
        }
        for (Map.Entry<Integer, Integer> e : new java.util.TreeMap<>(activeCounts).entrySet())
        {
            sig.append("a").append(e.getKey()).append(':').append(e.getValue()).append(';');
        }
        sig.append("n:").append(snap.notams().size());
        String newSig = sig.toString();
        if (newSig.equals(layerSignature))
        {
            return;
        }
        layerSignature = newSig;
        rootNode.removeAllChildren();

        // Static airspace catalogue grouped by zone type
        DefaultMutableTreeNode staticGroup = new DefaultMutableTreeNode("Static layers");
        Map<String, List<AirspaceLayer>> groups = new LinkedHashMap<>();
        snap.layers().values().stream()
            .sorted((a, b) -> Integer.compare(a.id(), b.id()))
            .forEach(l ->
            {
                String g = l.zoneType() == null || l.zoneType().isBlank() ? "Other" : l.zoneType();
                groups.computeIfAbsent(g, k -> new ArrayList<>()).add(l);
            });
        for (Map.Entry<String, List<AirspaceLayer>> e : groups.entrySet())
        {
            DefaultMutableTreeNode groupNode = new DefaultMutableTreeNode(e.getKey());
            for (AirspaceLayer layer : e.getValue())
            {
                groupNode.add(new DefaultMutableTreeNode(new LayerNode(layer,
                    activeCounts.getOrDefault(layer.id(), 0))));
            }
            staticGroup.add(groupNode);
        }
        rootNode.add(staticGroup);

        // Dynamic / active layers (explicit rows for R, D, Temp other, Temp restricted, TSA, ...)
        Map<Integer, String> labels = activeLayerLabels(snap);
        if (!labels.isEmpty())
        {
            DefaultMutableTreeNode activeGroup = new DefaultMutableTreeNode("Dynamic / active zones");
            for (Map.Entry<Integer, String> e : labels.entrySet())
            {
                activeGroup.add(new DefaultMutableTreeNode(new ActiveLayerNode(e.getKey(), e.getValue(),
                    activeCounts.getOrDefault(e.getKey(), 0))));
            }
            rootNode.add(activeGroup);
        }

        // NOTAM overlay toggle
        rootNode.add(new DefaultMutableTreeNode(new NotamNode(snap.notams().size())));

        treeModel.reload();
        for (int i = 0; i < layerTree.getRowCount(); i++)
        {
            layerTree.expandRow(i);
        }
    }

    private static Map<Integer, Integer> activeCountsByLayer(Snapshot snap)
    {
        Map<Integer, Integer> counts = new LinkedHashMap<>();
        for (Zone z : snap.activeZones())
        {
            Integer id = ShapePlanBuilder.effectiveZoneLayerId(z);
            if (id != null)
            {
                counts.merge(id, 1, Integer::sum);
            }
        }
        return counts;
    }

    private static Map<Integer, String> activeLayerLabels(Snapshot snap)
    {
        Map<Integer, String> labels = new java.util.TreeMap<>();
        Map<Integer, AirspaceLayer> catalog = new LinkedHashMap<>();
        for (AirspaceLayer l : snap.layers().values())
        {
            catalog.put(l.id(), l);
        }
        for (Zone z : snap.activeZones())
        {
            Integer id = ShapePlanBuilder.effectiveZoneLayerId(z);
            if (id == null || labels.containsKey(id))
            {
                continue;
            }
            AirspaceLayer l = catalog.get(id);
            String label;
            if (l != null && l.zoneName() != null && !l.zoneName().isBlank())
            {
                label = l.zoneName();
            }
            else if (z.type() != null && !z.type().isBlank())
            {
                label = AirspaceDisplay.typeLabel(z.type());
            }
            else
            {
                label = "Layer " + id;
            }
            labels.put(id, label);
        }
        return labels;
    }

    private void toggleLayer(int layerId)
    {
        AppSettings cur = cb.settings().copy();
        boolean now = !cur.isLayerVisible(layerId);
        cur.setLayerVisible(layerId, now);
        cb.applySettings(cur, false);
        updateLayerRendererState();
    }

    private void toggleNotams()
    {
        AppSettings cur = cb.settings().copy();
        cur.showNotams = !cur.showNotams;
        cb.applySettings(cur, false);
        updateLayerRendererState();
    }

    private void updateLayerRendererState()
    {
        layerTree.repaint();
    }

    // ------------------------------------------------------------------ selection / details

    private Zone selectedZone()
    {
        int row = zoneTable.getSelectedRow();
        if (row < 0)
        {
            return null;
        }
        int modelRow = zoneTable.convertRowIndexToModel(row);
        return zoneModel.zoneAt(modelRow);
    }

    private Notam selectedNotam()
    {
        int row = notamTable.getSelectedRow();
        if (row < 0)
        {
            return null;
        }
        int modelRow = notamTable.convertRowIndexToModel(row);
        return notamModel.notamAt(modelRow);
    }

    private void updateZoneDetail()
    {
        Zone z = selectedZone();
        if (z == null)
        {
            if (zoneModel.getRowCount() == 0)
            {
                zoneDetail.setText("No active zones.");
            }
            return;
        }
        String unit = cb.altitudeUnit();
        SkyMetadata meta = z.metadata() == null ? SkyMetadata.EMPTY : z.metadata();
        String rawType = z.type() != null && !z.type().isBlank() ? z.type()
            : (meta.type() != null ? meta.type() : null);
        StringBuilder sb = new StringBuilder();
        sb.append("Designator: ").append(z.designator() == null ? z.identity() : z.designator()).append('\n');
        if (meta.name() != null)
        {
            sb.append("Name: ").append(meta.name()).append('\n');
        }
        sb.append("Type: ").append(AirspaceDisplay.typeWithCode(rawType)).append('\n');
        sb.append("Status: Active\n");
        sb.append("Source: ").append(AirspaceDisplay.sourceLabel(z.endpointKind())).append('\n');
        sb.append("Lower limit: ").append(AirspaceDisplay.lowerLimit(z.limits())).append('\n');
        sb.append("Upper limit: ").append(AirspaceDisplay.upperLimit(z.limits())).append('\n');
        String full = AltitudeDisplay.full(z.limits(), unit);
        if (!"unknown".equals(full))
        {
            sb.append("Limits: ").append(full).append('\n');
        }
        String activity = AirspaceDisplay.activityLabel(meta.activityType());
        if (activity != null)
        {
            sb.append("Activity type: ").append(activity).append('\n');
        }
        String hours = AirspaceDisplay.hoursLabel(meta.hoursOfService());
        if (hours != null)
        {
            sb.append("Time of activity: ").append(hours).append('\n');
        }
        String airspaceClass = AirspaceDisplay.airspaceClassLabel(meta.airspaceClass());
        if (airspaceClass != null)
        {
            sb.append("Airspace class: ").append(airspaceClass).append('\n');
        }
        if (meta.remarks() != null)
        {
            sb.append("Remarks: ").append(meta.remarks()).append('\n');
        }
        if (meta.workingHoursRemarks() != null)
        {
            sb.append("Working hours remarks: ").append(meta.workingHoursRemarks()).append('\n');
        }
        zoneDetail.setText(sb.toString().trim());
        zoneDetail.setCaretPosition(0);
    }

    private void updateNotamDetail()
    {
        Notam n = selectedNotam();
        if (n == null)
        {
            if (notamModel.getRowCount() == 0)
            {
                notamDetail.setText("No NOTAMs.");
            }
            return;
        }
        String unit = cb.altitudeUnit();
        StringBuilder sb = new StringBuilder();
        sb.append("NOTAM: ").append(n.notamno()).append('\n');
        if (n.qCode() != null)
        {
            sb.append("Q-code: ").append(n.qCode()).append('\n');
        }
        sb.append("Valid from (UTC / local): ").append(TimeDisplay.utcAndLocal(n.start())).append('\n');
        sb.append("Valid to   (UTC / local): ").append(TimeDisplay.utcAndLocal(n.end())).append('\n');
        sb.append("Lower limit: ").append(AirspaceDisplay.lowerLimit(n.limits())).append('\n');
        sb.append("Upper limit: ").append(AirspaceDisplay.upperLimit(n.limits())).append('\n');
        String full = AltitudeDisplay.full(n.limits(), unit);
        if (!"unknown".equals(full))
        {
            sb.append("Limits: ").append(full).append('\n');
        }
        if (n.fRaw() != null || n.gRaw() != null)
        {
            sb.append("F: ").append(n.fRaw() == null ? "—" : n.fRaw())
                .append("    G: ").append(n.gRaw() == null ? "—" : n.gRaw()).append('\n');
        }
        if (n.qLineLower() != null || n.qLineUpper() != null)
        {
            sb.append("Q-line limits: ").append(n.qLineLower() == null ? "—" : n.qLineLower())
                .append(" / ").append(n.qLineUpper() == null ? "—" : n.qLineUpper()).append('\n');
        }
        if (n.coordinates() != null)
        {
            sb.append("Coordinates/radius: ").append(n.coordinates())
                .append(n.radius() == null ? "" : " R=" + n.radius() + " NM").append('\n');
        }
        sb.append('\n');
        if (n.formatted() != null)
        {
            sb.append(n.formatted());
        }
        else if (n.eText() != null)
        {
            sb.append(n.eText());
        }
        notamDetail.setText(sb.toString());
        notamDetail.setCaretPosition(0);
    }

    private void selectSelectedZoneOnMap()
    {
        Zone z = selectedZone();
        if (z != null)
        {
            cb.selectShape(ShapePlanBuilder.shapeKeyForZone(z));
        }
    }

    private void selectSelectedNotamOnMap()
    {
        Notam n = selectedNotam();
        if (n != null && n.hasGeometry())
        {
            cb.selectShape("nt:" + ShapePlanBuilder.sanitizeKey(n.notamno()));
        }
    }

    private void goToSelectedZone()
    {
        Zone z = selectedZone();
        if (z != null)
        {
            cb.goToShape(ShapePlanBuilder.shapeKeyForZone(z));
        }
    }

    private void goToSelectedNotam()
    {
        Notam n = selectedNotam();
        if (n != null && n.hasGeometry())
        {
            cb.goToShape("nt:" + ShapePlanBuilder.sanitizeKey(n.notamno()));
        }
    }

    // ------------------------------------------------------------------ status

    private void updateStatus()
    {
        PollingCoordinator coord = cb.coordinator();
        Snapshot snap = this.snapshot;
        AppSettings s = cb.settings();
        if (coord == null)
        {
            statusLabel.setText("Starting…");
            return;
        }
        Map<String, EndpointStatus> statuses = coord.store().statuses();
        boolean anyError = statuses.values().stream().anyMatch(st -> !st.ok());
        boolean anySuccess = statuses.values().stream().anyMatch(st -> st.lastSuccess() != null);
        Instant latest = statuses.values().stream()
            .map(EndpointStatus::lastSuccess)
            .filter(Objects::nonNull)
            .max(Instant::compareTo)
            .orElse(null);
        String state;
        if (!anySuccess)
        {
            state = "Offline / waiting for data";
        }
        else if (anyError)
        {
            state = "Partial — some endpoints failed";
        }
        else
        {
            state = "OK";
        }
        String time = latest == null ? "" : " — updated " + TimeDisplay.utcAndLocal(latest);
        statusLabel.setText(state + time);
        List<String> errors = new ArrayList<>();
        for (Map.Entry<String, EndpointStatus> e : statuses.entrySet())
        {
            if (!e.getValue().ok())
            {
                errors.add(e.getKey() + ": " + e.getValue().lastError());
            }
        }
        statusLabel.setToolTipText(errors.isEmpty() ? null : String.join("; ", errors));

        StringBuilder counts = new StringBuilder();
        counts.append("Zones: ").append(zoneRowCount)
            .append(" · NOTAMs: ").append(snap.notams().size())
            .append(" · pending shapes: ").append(cb.pendingShapes());
        int total = coord.staticEnrichTotal();
        if (total > 0)
        {
            counts.append(" · limits ").append(coord.staticEnrichResolved()).append('/').append(total);
        }
        int dt = coord.dynEnrichTotal();
        if (dt > 0)
        {
            counts.append(" · zone limits ").append(coord.dynEnrichResolved()).append('/').append(dt);
        }
        counts.append(" · 3D ").append(s != null && s.renderAltitude3D ? "on" : "off");
        countsLabel.setText(counts.toString());
    }

    // ------------------------------------------------------------------ settings dialog

    private void openSettingsDialog()
    {
        Window owner = SwingUtilities.getWindowAncestor(this);
        JDialog dialog = new JDialog(owner, "FinNOTAM Settings", JDialog.ModalityType.APPLICATION_MODAL);
        dialog.setContentPane(new SettingsPanel(cb, dialog));
        dialog.pack();
        dialog.setLocationRelativeTo(this);
        dialog.setVisible(true);
    }

    @Override
    public void removeNotify()
    {
        statusTimer.stop();
        super.removeNotify();
    }

    /** Re-reads settings (e.g. after external changes) and refreshes the layer list and tables. */
    public void refreshFromSettings()
    {
        updateLayerRendererState();
        refreshZoneRows();
        updateZoneDetail();
        updateNotamDetail();
        updateStatus();
    }

    private void refreshZoneRows()
    {
        List<Zone> rows = ActiveZoneListBuilder.build(this.snapshot, cb.settings());
        zoneRowCount = rows.size();
        zoneModel.setZones(rows);
    }

    // ------------------------------------------------------------------ helper classes

    private static String zoneSource(String kind)
    {
        if (kind == null)
        {
            return "—";
        }
        if (kind.startsWith(PollingCoordinator.KIND_STATIC_PREFIX))
        {
            return AirspaceDisplay.sourceLabel(kind);
        }
        return switch (kind)
        {
            case PollingCoordinator.KIND_AIPSUP -> "AIP SUP (active)";
            case PollingCoordinator.KIND_NOTAM -> "Active R/D (NOTAM/AUP)";
            case PollingCoordinator.KIND_DYN8 -> "AUP/UUP FBZ";
            case PollingCoordinator.KIND_DYN10 -> "AUP/UUP TRA";
            case PollingCoordinator.KIND_DYN11 -> "AUP/UUP TSA";
            case PollingCoordinator.KIND_DYN12 -> "AUP/UUP CBA";
            default -> kind;
        };
    }

    private record LayerNode(AirspaceLayer layer, int activeCount)
    {
        @Override
        public String toString()
        {
            return layer.zoneName();
        }
    }

    private record ActiveLayerNode(int layerId, String label, int activeCount)
    {
        @Override
        public String toString()
        {
            return label;
        }
    }

    private record NotamNode(int count)
    {
        @Override
        public String toString()
        {
            return "NOTAMs";
        }
    }

    private class CheckBoxRenderer extends JCheckBox implements TreeCellRenderer
    {
        CheckBoxRenderer()
        {
            setOpaque(true);
        }

        @Override
        public Component getTreeCellRendererComponent(JTree tree, Object value, boolean selected,
                                                      boolean expanded, boolean leaf, int row, boolean hasFocus)
        {
            if (value instanceof DefaultMutableTreeNode node)
            {
                Object obj = node.getUserObject();
                if (obj instanceof LayerNode ln)
                {
                    AirspaceLayer layer = ln.layer();
                    AppSettings s = cb.settings();
                    setVisible(true);
                    setSelected(s.isLayerVisible(layer.id()));
                    Color swatch = ShapePlanBuilder.parseHex(layer.strokeColorHex(),
                        ShapePlanBuilder.defaultColor(layer.zoneName(), layer.zoneType(), "static"));
                    String color = String.format("#%02x%02x%02x", swatch.getRed(), swatch.getGreen(),
                        swatch.getBlue());
                    String counts = ln.activeCount() > 0
                        ? " - " + layer.features().size() + " static, " + ln.activeCount() + " active"
                        : " - " + layer.features().size();
                    setText("<html><font color='" + color + "'>■</font> " + escapeHtml(layer.zoneName())
                        + " <span style='color:#888'>(" + counts + ")</span></html>");
                    setFont(tree.getFont());
                    if (selected)
                    {
                        setBackground(tree.getBackground().darker());
                    }
                    else
                    {
                        setBackground(tree.getBackground());
                    }
                    return this;
                }
                if (obj instanceof ActiveLayerNode an)
                {
                    AppSettings s = cb.settings();
                    setVisible(true);
                    setSelected(s.isLayerVisible(an.layerId()));
                    setText("<html>" + escapeHtml(an.label())
                        + " <span style='color:#888'>(" + an.activeCount() + " active)</span></html>");
                    setFont(tree.getFont());
                    setBackground(selected ? tree.getBackground().darker() : tree.getBackground());
                    return this;
                }
                if (obj instanceof NotamNode nn)
                {
                    AppSettings s = cb.settings();
                    setVisible(true);
                    setSelected(s.showNotams);
                    setText("<html>NOTAMs <span style='color:#888'>(" + nn.count() + ")</span></html>");
                    setFont(tree.getFont());
                    setBackground(selected ? tree.getBackground().darker() : tree.getBackground());
                    return this;
                }
            }
            setVisible(true);
            setSelected(false);
            String text = value == null ? "" : value.toString();
            setText("<html><b>" + escapeHtml(text) + "</b></html>");
            setFont(tree.getFont().deriveFont(Font.BOLD));
            setBackground(tree.getBackground());
            return this;
        }
    }

    private static String escapeHtml(String s)
    {
        if (s == null)
        {
            return "";
        }
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static class ZoneTableModel extends AbstractTableModel
    {
        private static final String[] COLS = {"Designator", "Name", "Type", "Source", "Limits", "Activity"};
        private final PluginCallbacks cb;
        private List<Zone> all = List.of();
        private List<Zone> filtered = List.of();
        private String filter = "";

        ZoneTableModel(PluginCallbacks cb)
        {
            this.cb = cb;
        }

        void setZones(List<Zone> zones)
        {
            all = zones == null ? List.of() : new ArrayList<>(zones);
            applyFilter();
        }

        void setFilter(String f)
        {
            filter = f == null ? "" : f.trim().toLowerCase(Locale.ROOT);
            applyFilter();
        }

        private void applyFilter()
        {
            if (filter.isEmpty())
            {
                filtered = all;
            }
            else
            {
                List<Zone> out = new ArrayList<>();
                for (Zone z : all)
                {
                    SkyMetadata meta = z.metadata() == null ? SkyMetadata.EMPTY : z.metadata();
                    String hay = (nz(z.designator()) + " " + nz(z.type()) + " " + nz(z.identity()) + " "
                        + nz(meta.name()) + " " + nz(meta.activityType()) + " " + nz(meta.hoursOfService())
                        + " " + nz(meta.remarks()) + " " + zoneSource(z.endpointKind()) + " "
                        + limitsHaystack(z.limits())).toLowerCase(Locale.ROOT);
                    if (hay.contains(filter))
                    {
                        out.add(z);
                    }
                }
                filtered = out;
            }
            fireTableDataChanged();
        }

        Zone zoneAt(int modelRow)
        {
            return modelRow >= 0 && modelRow < filtered.size() ? filtered.get(modelRow) : null;
        }

        @Override
        public int getRowCount()
        {
            return filtered.size();
        }

        @Override
        public int getColumnCount()
        {
            return COLS.length;
        }

        @Override
        public String getColumnName(int col)
        {
            return COLS[col];
        }

        @Override
        public Object getValueAt(int row, int col)
        {
            Zone z = filtered.get(row);
            SkyMetadata meta = z.metadata() == null ? SkyMetadata.EMPTY : z.metadata();
            String rawType = z.type() != null && !z.type().isBlank() ? z.type() : meta.type();
            return switch (col)
            {
                case 0 -> z.designator() != null ? z.designator() : z.identity();
                case 1 -> meta.name() != null ? meta.name() : "—";
                case 2 -> AirspaceDisplay.typeWithCode(rawType);
                case 3 -> AirspaceDisplay.sourceLabel(z.endpointKind());
                case 4 -> AltitudeDisplay.full(z.limits(), cb.altitudeUnit());
                case 5 -> {
                    String hours = AirspaceDisplay.hoursLabel(meta.hoursOfService());
                    String activity = AirspaceDisplay.activityLabel(meta.activityType());
                    if (hours != null && activity != null) yield hours + " · " + activity;
                    if (hours != null) yield hours;
                    if (activity != null) yield activity;
                    yield "Active";
                }
                default -> "";
            };
        }
    }

    private static class NotamTableModel extends AbstractTableModel
    {
        private static final String[] COLS = {"NOTAM", "Q-code", "From (UTC / local)", "To (UTC / local)", "Limits"};
        private final PluginCallbacks cb;
        private List<Notam> all = List.of();
        private List<Notam> filtered = List.of();
        private String filter = "";

        NotamTableModel(PluginCallbacks cb)
        {
            this.cb = cb;
        }

        void setNotams(List<Notam> notams)
        {
            all = notams == null ? List.of() : new ArrayList<>(notams);
            applyFilter();
        }

        void setFilter(String f)
        {
            filter = f == null ? "" : f.trim().toLowerCase(Locale.ROOT);
            applyFilter();
        }

        private void applyFilter()
        {
            if (filter.isEmpty())
            {
                filtered = all;
            }
            else
            {
                List<Notam> out = new ArrayList<>();
                for (Notam n : all)
                {
                    String hay = (nz(n.notamno()) + " " + nz(n.qCode()) + " " + nz(n.eText()) + " "
                        + nz(n.formatted()) + " " + limitsHaystack(n.limits())).toLowerCase(Locale.ROOT);
                    if (hay.contains(filter))
                    {
                        out.add(n);
                    }
                }
                filtered = out;
            }
            fireTableDataChanged();
        }

        Notam notamAt(int modelRow)
        {
            return modelRow >= 0 && modelRow < filtered.size() ? filtered.get(modelRow) : null;
        }

        @Override
        public int getRowCount()
        {
            return filtered.size();
        }

        @Override
        public int getColumnCount()
        {
            return COLS.length;
        }

        @Override
        public String getColumnName(int col)
        {
            return COLS[col];
        }

        @Override
        public Object getValueAt(int row, int col)
        {
            Notam n = filtered.get(row);
            return switch (col)
            {
                case 0 -> n.notamno();
                case 1 -> n.qCode() == null ? "—" : n.qCode();
                case 2 -> TimeDisplay.utcAndLocal(n.start());
                case 3 -> TimeDisplay.utcAndLocal(n.end());
                case 4 -> AltitudeDisplay.full(n.limits(), cb.altitudeUnit());
                default -> "";
            };
        }
    }

    private static String nz(String s)
    {
        return s == null ? "" : s;
    }

    private static String limitsHaystack(VerticalLimits l)
    {
        if (l == null)
        {
            return "";
        }
        return nz(l.rawLower()) + " " + nz(l.rawUpper()) + " " + nz(l.source());
    }
}
