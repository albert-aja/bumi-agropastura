package com.bumi.agropastura.fire;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Map;

public interface RainHistoryClient {

    /** Rain per finished farm-local day. Days the provider has no value for are left out. */
    Map<LocalDate, Double> daily(double lat, double lon, ZoneId zone, int pastDays);
}
