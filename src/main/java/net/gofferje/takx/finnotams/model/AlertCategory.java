package net.gofferje.takx.finnotams.model;

/** Selectable object categories for new-object notifications/sounds. */
public enum AlertCategory
{
    ACTIVE_RD("Active R/D/P (NOTAM/AUP)",
        "Active restricted, danger or prohibited zones from the NOTAM/AUP endpoint"),
    AIP_SUP("AIP SUP temporary zones",
        "Active temporary zones published by AIP SUP"),
    AUP_TRA("AUP/UUP TRA",
        "Temporary reserved areas from AUP/UUP"),
    AUP_TSA("AUP/UUP TSA",
        "Temporary segregated areas from AUP/UUP"),
    AUP_CBA("AUP/UUP CBA",
        "Cross-border areas from AUP/UUP"),
    AUP_FBZ("AUP/UUP FBZ",
        "Free-route airspace activation zones from AUP/UUP"),
    NOTAM("EFIN NOTAMs",
        "New EFIN NOTAM entries with mapped circle geometry"),
    STATIC_RD("Static R/D/P & temporary areas",
        "New features in static R, D, P and temporary restricted/danger layers"),
    STATIC_UAS("Static UAS zones",
        "New features in static UAS layers"),
    STATIC_OTHER("Other static airspace",
        "New features in other static airspace layers (CTR, TMA, FIR, ...)");

    private final String label;
    private final String description;

    AlertCategory(String label, String description)
    {
        this.label = label;
        this.description = description;
    }

    public String label()
    {
        return label;
    }

    public String description()
    {
        return description;
    }
}
