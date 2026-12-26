package com.bumi.agropastura.fire;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Map;

/** Noon weather observations and 24-hour rain ending at noon for Canadian FWI calculation. */
public interface FireWeatherClient {

    Map<LocalDate, FireWeatherIndex.Weather> noon(double lat, double lon, ZoneId zone, int pastDays);
}
