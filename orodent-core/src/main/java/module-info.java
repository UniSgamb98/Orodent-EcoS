module com.orodent.ecos.core {
    requires transitive java.sql;
    requires java.xml;

    exports com.orodent.ecos.core;
    exports com.orodent.ecos.core.csv;
    exports com.orodent.ecos.core.xlsx;
    exports com.orodent.ecos.core.math;
    exports com.orodent.ecos.core.gs1;
}
