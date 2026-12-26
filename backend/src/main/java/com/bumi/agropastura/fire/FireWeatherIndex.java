package com.bumi.agropastura.fire;

/**
 * Canadian Forest Fire Weather Index (FWI) System.
 *
 * <p>Core moisture code and index equations: Van Wagner, C.E. &amp; Pickett, T.L. (1985),
 * <em>Equations and FORTRAN program for the Canadian Forest Fire Weather Index System</em>,
 * Canadian Forestry Service, Forestry Technical Report 33 (pp. 4–10); and Van Wagner, C.E. (1987),
 * Forestry Technical Report 35.
 *
 * <p>Latitude-adjusted day-length factors ({@code Le} for DMC, {@code Lf} for DC) follow the
 * equatorial and regional bands used in the open-source {@code cffdrs} package / Lawson &amp;
 * Armitage (2008), <em>Weather guide for the Canadian Forest Fire Danger Rating System</em>,
 * keeping equatorial latitudes (10°S to 10°N) constant at {@code Le = 9.0} and {@code Lf = 1.4}.
 */
public final class FireWeatherIndex {

    public static final Codes START = new Codes(85.0, 6.0, 15.0);

    private static final double[] LE_NORTH_HIGH = {6.5, 7.5, 9.0, 12.8, 13.9, 13.9, 12.4, 10.9, 9.4, 8.0, 7.0, 6.0};
    private static final double[] LE_NORTH_LOW = {7.9, 8.4, 8.9, 9.5, 9.9, 10.2, 10.1, 9.7, 9.1, 8.6, 8.1, 7.8};
    private static final double[] LE_SOUTH_LOW = {10.1, 9.6, 9.1, 8.5, 8.1, 7.8, 7.9, 8.3, 8.9, 9.4, 9.9, 10.2};
    private static final double[] LE_SOUTH_HIGH = {11.5, 10.5, 9.2, 7.9, 6.8, 6.2, 6.5, 7.4, 8.7, 10.0, 11.2, 11.8};

    private static final double[] LF_NORTH = {-1.6, -1.6, -1.6, 0.9, 3.8, 5.8, 6.4, 5.0, 2.4, 0.4, -1.6, -1.6};
    private static final double[] LF_SOUTH = {6.4, 5.0, 2.4, 0.4, -1.6, -1.6, -1.6, -1.6, -1.6, 0.9, 3.8, 5.8};

    public record Weather(double tempC, double rhPct, double windKmh, double rain24Mm) {
    }

    public record Codes(double ffmc, double dmc, double dc) {
    }

    public record Index(Codes codes, double isi, double bui, double fwi) {
    }

    private FireWeatherIndex() {
    }

    public static Index next(Codes yesterday, Weather noon, int month, double latitude) {
        if (month < 1 || month > 12) throw new IllegalArgumentException("month must be 1..12");
        double temp = noon.tempC();
        double rh = clamp(noon.rhPct(), 0.0, 100.0);
        double wind = Math.max(0.0, noon.windKmh());
        double rain = Math.max(0.0, noon.rain24Mm());

        double ffmc = ffmc(clamp(yesterday.ffmc(), 0.0, 101.0), temp, rh, wind, rain);
        double dmc = dmc(Math.max(0.0, yesterday.dmc()), temp, rh, rain, le(month, latitude));
        double dc = dc(Math.max(0.0, yesterday.dc()), temp, rain, lf(month, latitude));
        double isi = isi(ffmc, wind);
        double bui = bui(dmc, dc);
        double fwi = fwi(isi, bui);

        return new Index(new Codes(finite(ffmc), finite(dmc), finite(dc)),
                finite(isi), finite(bui), finite(fwi));
    }

    static double le(int month, double latitude) {
        int i = month - 1;
        if (latitude > 30.0) return LE_NORTH_HIGH[i];
        if (latitude > 10.0) return LE_NORTH_LOW[i];
        if (latitude >= -10.0) return 9.0;
        if (latitude >= -30.0) return LE_SOUTH_LOW[i];
        return LE_SOUTH_HIGH[i];
    }

    static double lf(int month, double latitude) {
        int i = month - 1;
        if (latitude > 10.0) return LF_NORTH[i];
        if (latitude >= -10.0) return 1.4;
        return LF_SOUTH[i];
    }

    private static double ffmc(double ffmc0, double temp, double rh, double wind, double rain) {
        double mo = 147.2 * (101.0 - ffmc0) / (59.5 + ffmc0);
        if (rain > 0.5) {
            double rf = rain - 0.5;
            double mr = mo + 42.5 * rf * Math.exp(-100.0 / (251.0 - mo)) * (1.0 - Math.exp(-6.93 / rf));
            if (mo > 150.0) {
                mr += 0.0015 * Math.pow(mo - 150.0, 2) * Math.sqrt(rf);
            }
            mo = Math.min(mr, 250.0);
        }
        double ed = 0.942 * Math.pow(rh, 0.679)
                + 11.0 * Math.exp((rh - 100.0) / 10.0)
                + 0.18 * (21.1 - temp) * (1.0 - Math.exp(-0.115 * rh));
        double m;
        if (mo > ed) {
            double ko = 0.424 * (1.0 - Math.pow(rh / 100.0, 1.7))
                    + 0.0694 * Math.sqrt(wind) * (1.0 - Math.pow(rh / 100.0, 8.0));
            double kd = ko * 0.581 * Math.exp(0.0365 * temp);
            m = ed + (mo - ed) * Math.pow(10.0, -kd);
        } else {
            double ew = 0.618 * Math.pow(rh, 0.753)
                    + 10.0 * Math.exp((rh - 100.0) / 10.0)
                    + 0.18 * (21.1 - temp) * (1.0 - Math.exp(-0.115 * rh));
            if (mo < ew) {
                double k1 = 0.424 * (1.0 - Math.pow((100.0 - rh) / 100.0, 1.7))
                        + 0.0694 * Math.sqrt(wind) * (1.0 - Math.pow((100.0 - rh) / 100.0, 8.0));
                double kw = k1 * 0.581 * Math.exp(0.0365 * temp);
                m = ew - (ew - mo) * Math.pow(10.0, -kw);
            } else {
                m = mo;
            }
        }
        return clamp(59.5 * (250.0 - m) / (147.2 + m), 0.0, 101.0);
    }

    private static double dmc(double dmc0, double temp, double rh, double rain, double le) {
        double pr = dmc0;
        if (rain > 1.5) {
            double re = 0.92 * rain - 1.27;
            double mo = 20.0 + Math.exp(5.6348 - dmc0 / 43.43);
            double b;
            if (dmc0 <= 33.0) {
                b = 100.0 / (0.5 + 0.3 * dmc0);
            } else if (dmc0 <= 65.0) {
                b = 14.0 - 1.3 * Math.log(dmc0);
            } else {
                b = 6.2 * Math.log(dmc0) - 17.2;
            }
            double mr = mo + 1000.0 * re / (48.77 + b * re);
            pr = Math.max(0.0, 244.72 - 43.43 * Math.log(mr - 20.0));
        }
        double t = Math.max(temp, -1.1);
        double k = 1.894 * (t + 1.1) * (100.0 - rh) * le * 1e-6;
        return Math.max(0.0, pr + 100.0 * k);
    }

    private static double dc(double dc0, double temp, double rain, double lf) {
        double dr = dc0;
        if (rain > 2.8) {
            double rd = 0.83 * rain - 1.27;
            double qo = 800.0 * Math.exp(-dc0 / 400.0);
            double qr = qo + 3.937 * rd;
            dr = Math.max(0.0, 400.0 * Math.log(800.0 / qr));
        }
        double t = Math.max(temp, -2.8);
        double v = Math.max(0.0, 0.36 * (t + 2.8) + lf);
        return Math.max(0.0, dr + 0.5 * v);
    }

    private static double isi(double ffmc, double wind) {
        double m = 147.2 * (101.0 - ffmc) / (59.5 + ffmc);
        double fw = Math.exp(0.05039 * wind);
        double ff = 91.9 * Math.exp(-0.1386 * m) * (1.0 + Math.pow(m, 5.31) / 4.93e7);
        return Math.max(0.0, 0.208 * fw * ff);
    }

    private static double bui(double dmc, double dc) {
        if (dmc == 0.0 && dc == 0.0) return 0.0;
        double bui = dmc <= 0.4 * dc
                ? 0.8 * dmc * dc / (dmc + 0.4 * dc)
                : dmc - (1.0 - 0.8 * dc / (dmc + 0.4 * dc)) * (0.92 + Math.pow(0.0114 * dmc, 1.7));
        return Math.max(0.0, bui);
    }

    private static double fwi(double isi, double bui) {
        double fd = bui <= 80.0
                ? 0.626 * Math.pow(bui, 0.809) + 2.0
                : 1000.0 / (25.0 + 108.64 * Math.exp(-0.023 * bui));
        double bb = 0.1 * isi * fd;
        double s = bb > 1.0 ? Math.exp(2.72 * Math.pow(0.434 * Math.log(bb), 0.647)) : bb;
        return Math.max(0.0, s);
    }

    private static double clamp(double v, double lo, double hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private static double finite(double v) {
        return Double.isFinite(v) ? Math.max(0.0, v) : 0.0;
    }
}
