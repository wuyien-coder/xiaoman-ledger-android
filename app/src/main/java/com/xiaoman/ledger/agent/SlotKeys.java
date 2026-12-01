package com.xiaoman.ledger.agent;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/** Whitelist of slot names that may cross the gateway boundary. */
public final class SlotKeys {
    public static final String INTENT = "intent";
    public static final String PERIOD = "period";
    public static final String TYPE = "type";
    public static final String CATEGORY = "category";
    public static final String METRIC = "metric";
    public static final String CHART_TYPE = "chart_type";
    public static final String DIMENSION = "dimension";
    public static final String AGGREGATION = "aggregation";
    public static final String LOCALE = "locale";

    /** Only these keys are ever serialized into a gateway request. */
    public static final Set<String> ALLOWED = Collections.unmodifiableSet(new LinkedHashSet<>(Arrays.asList(
            INTENT, PERIOD, TYPE, CATEGORY, METRIC, CHART_TYPE, DIMENSION, AGGREGATION, LOCALE)));

    private SlotKeys() { }

    public static boolean isAllowed(String key) {
        return key != null && ALLOWED.contains(key);
    }
}
