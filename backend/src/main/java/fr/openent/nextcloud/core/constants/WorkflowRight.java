package fr.openent.nextcloud.core.constants;

public class WorkflowRight {

    public static final String VIEW = "view";
    public static final String ADMIN_DESKTOP = "admin.desktop";
    /** Access to the providers configured with {@code "right": "nuage"} (Nuage of the Ministry of Education). */
    public static final String NUAGE = "nuage";

    private WorkflowRight() {
        throw new IllegalStateException("Utility class");
    }
}
