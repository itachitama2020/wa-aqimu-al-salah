package com.awqat.masjid;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;

public final class PrayerEngine {
    public enum Prayer {
        FAJR("الفجر"), SUNRISE("الشروق"), DHUHR("الظهر"), ASR("العصر"),
        MAGHRIB("المغرب"), ISHA("العشاء");

        public final String label;

        Prayer(String label) {
            this.label = label;
        }

        boolean isFridayPrayer(LocalDate date) {
            return this == DHUHR && date.getDayOfWeek() == java.time.DayOfWeek.FRIDAY;
        }

        String label(LocalDate date) {
            return isFridayPrayer(date) ? "صلاة الجمعة" : label;
        }

        String shortLabel(LocalDate date) {
            return isFridayPrayer(date) ? "الجمعة" : label;
        }
    }

    // Angle and interval conventions: https://praytimes.org/calculation
    // Regional parameters: https://api.aladhan.com/v1/methods
    public enum Method {
        UMM_AL_QURA("أم القرى · السعودية", 18.5, 0, 90),
        MUSLIM_WORLD_LEAGUE("رابطة العالم الإسلامي", 18, 17),
        MOONSIGHTING("لجنة تحرّي الهلال العالمية", 18, 18, 0, 0, 3, 0, 5, 0),
        ISNA("الجمعية الإسلامية لأمريكا الشمالية", 15, 15),
        EGYPT("الهيئة المصرية العامة للمساحة", 19.5, 17.5),
        KARACHI("جامعة العلوم الإسلامية · كراتشي", 18, 18),
        KUWAIT("الكويت", 18, 17.5),
        QATAR("قطر", 18, 0, 90),
        GULF("منطقة الخليج", 19.5, 0, 90),
        DUBAI("دبي · حساب تقريبي", 18.2, 18.2, 0, 0, 3, -3, 3, 3),
        JORDAN("الأردن", 18, 18, 0, 0, 5, 0, 0, 0),
        TURKEY("تركيا · تقريب ديانت", 18, 17, 0, 0, 7, -7, 5, 4),
        TEHRAN("معهد الجيوفيزياء · طهران", 17.7, 14, 0, 4.5, 0, 0, 0, 0),
        JAFARI("الطريقة الجعفرية · قم", 16, 14, 0, 4, 0, 0, 0, 0),
        MOROCCO("المغرب", 19, 17),
        ALGERIA("الجزائر", 18, 17),
        TUNISIA("تونس", 18, 18),
        FRANCE("مسلمو فرنسا", 12, 12),
        RUSSIA("الإدارة الروحية لمسلمي روسيا", 16, 15),
        PORTUGAL("الجالية الإسلامية · لشبونة", 18, 0, 77, 0, 3, 0, 0, 0),
        MALAYSIA("ماليزيا · جاكيم", 20, 18),
        INDONESIA("وزارة الشؤون الدينية · إندونيسيا", 20, 18),
        SINGAPORE("المجلس الإسلامي · سنغافورة", 20, 18),
        CUSTOM("زوايا مخصصة", 18, 17);

        public final String label;
        public final double fajrAngle;
        public final double ishaAngle;
        public final int ishaMinutes;
        private final double maghribAngle;
        private final int maghribMinutes;
        private final int sunriseAdjustment;
        private final int dhuhrAdjustment;
        private final int asrAdjustment;

        Method(String label, double fajrAngle, double ishaAngle) {
            this(label, fajrAngle, ishaAngle, 0, 0, 0, 0, 1, 0);
        }

        Method(String label, double fajrAngle, double ishaAngle, int ishaMinutes) {
            this(label, fajrAngle, ishaAngle, ishaMinutes, 0, 0, 0, 0, 0);
        }

        Method(String label, double fajrAngle, double ishaAngle, int ishaMinutes,
               double maghribAngle, int maghribMinutes, int sunriseAdjustment,
               int dhuhrAdjustment, int asrAdjustment) {
            this.label = label;
            this.fajrAngle = fajrAngle;
            this.ishaAngle = ishaAngle;
            this.ishaMinutes = ishaMinutes;
            this.maghribAngle = maghribAngle;
            this.maghribMinutes = maghribMinutes;
            this.sunriseAdjustment = sunriseAdjustment;
            this.dhuhrAdjustment = dhuhrAdjustment;
            this.asrAdjustment = asrAdjustment;
        }
    }

    public enum HighLatitude {
        MIDDLE("نصف الليل"),
        SEVENTH("سبع الليل"),
        ANGLE("النسبة حسب زاوية الشفق");

        public final String label;

        HighLatitude(String label) {
            this.label = label;
        }

        double portion(double angle) {
            switch (this) {
                case SEVENTH: return 1.0 / 7;
                case ANGLE: return angle / 60;
                default: return 0.5;
            }
        }
    }

    private static final int DAY_MINUTES = 1440;
    private static final double HORIZON = -0.833;
    private static final double POLAR_REFERENCE_LATITUDE = 48.5;
    private static final int[] TWILIGHT_DAYS = {0, 91, 137, 183, 229, 275, 366};
    private static final double[] MORNING_TWILIGHT = {28.65, 19.44, 32.74, 48.1, 32.74, 19.44, 28.65};
    private static final double[] EVENING_TWILIGHT = {25.6, 2.05, -9.21, 6.14, -9.21, 2.05, 25.6};

    private PrayerEngine() {}

    public static final class Angles {
        final double fajr;
        final double isha;
        final double maghrib;

        public Angles(double fajr, double isha, double maghrib) {
            if (!(fajr >= 1 && fajr <= 30 && isha >= 1 && isha <= 30
                    && maghrib >= 0 && maghrib < isha)) {
                throw new IllegalArgumentException("Invalid prayer angles");
            }
            this.fajr = fajr;
            this.isha = isha;
            this.maghrib = maghrib;
        }
    }

    public static Map<Prayer, ZonedDateTime> calculate(LocalDate date, double latitude,
            double longitude, ZoneId zone, Method method, boolean hanafi, HighLatitude high) {
        return calculate(date, latitude, longitude, zone, method, hanafi, high, Collections.emptyMap());
    }

    public static Map<Prayer, ZonedDateTime> calculate(LocalDate date, double latitude,
            double longitude, ZoneId zone, Method method, boolean hanafi, HighLatitude high,
            Map<Prayer, Integer> offsets) {
        return calculate(date, latitude, longitude, zone, method, hanafi, high, offsets, 0);
    }

    public static Map<Prayer, ZonedDateTime> calculate(LocalDate date, double latitude,
            double longitude, ZoneId zone, Method method, boolean hanafi, HighLatitude high,
            Map<Prayer, Integer> offsets, int saudiCalendarAdjustment) {
        return calculate(date, latitude, longitude, zone, method, hanafi, high, offsets,
                saudiCalendarAdjustment, null);
    }

    public static Map<Prayer, ZonedDateTime> calculate(LocalDate date, double latitude,
            double longitude, ZoneId zone, Method method, boolean hanafi, HighLatitude high,
            Map<Prayer, Integer> offsets, int saudiCalendarAdjustment, Angles custom) {
        if (!Double.isFinite(latitude) || Math.abs(latitude) > 90
                || !Double.isFinite(longitude) || Math.abs(longitude) > 180) {
            throw new IllegalArgumentException("Coordinates out of range");
        }

        SolarDay today = new SolarDay(date, latitude, longitude, zone);
        SolarDay yesterday = new SolarDay(date.minusDays(1), latitude, longitude, zone);
        SolarDay tomorrow = new SolarDay(date.plusDays(1), latitude, longitude, zone);
        double morningNight = Math.max(1, today.sunrise - yesterday.sunset);
        double eveningNight = Math.max(1, tomorrow.sunrise - today.sunset);
        boolean useCustom = method == Method.CUSTOM && custom != null;
        double fajrAngle = useCustom ? custom.fajr : method.fajrAngle;
        double ishaAngle = useCustom ? custom.isha : method.ishaAngle;
        double maghribAngle = useCustom ? custom.maghrib : method.maghribAngle;
        double morningLimit = morningNight * high.portion(fajrAngle);
        double eveningLimit = eveningNight * high.portion(ishaAngle);
        if (method == Method.MOONSIGHTING) {
            morningLimit = Math.min(morningLimit, seasonalTwilight(date, latitude, MORNING_TWILIGHT));
            eveningLimit = Math.min(eveningLimit, seasonalTwilight(date, latitude, EVENING_TWILIGHT));
            if (Math.abs(latitude) >= 55) {
                morningLimit = Math.min(morningLimit, morningNight / 7);
                eveningLimit = Math.min(eveningLimit, eveningNight / 7);
            }
        }
        double fajr = today.crossing(-fajrAngle, false);
        double asr = today.afternoon(hanafi ? 2 : 1);
        double maghrib = today.sunset + method.maghribMinutes;
        if (maghribAngle > 0) {
            double crossing = today.crossing(-maghribAngle, true);
            maghrib = Double.isFinite(crossing) ? crossing : today.sunset + eveningNight / 12;
        }

        int ishaInterval = method.ishaMinutes;
        // Published Umm al-Qura prayer tables apply the interval to the civil day in Ramadan.
        if (method == Method.UMM_AL_QURA && HijriEngine.date(date,
                HijriEngine.Calendar.SAUDI, saudiCalendarAdjustment).month == 9) {
            ishaInterval += 30;
        }
        double isha;
        if (ishaInterval > 0) {
            isha = Math.min(maghrib + ishaInterval, today.sunset + eveningNight / 2);
        } else {
            isha = today.crossing(-ishaAngle, true);
            double latestIsha = today.sunset + eveningLimit;
            isha = Double.isFinite(isha) ? Math.min(isha, latestIsha) : latestIsha;
        }
        double earliestFajr = today.sunrise - morningLimit;
        fajr = Double.isFinite(fajr) ? Math.max(fajr, earliestFajr) : earliestFajr;

        // Rounding and regional margins must not cross nearby solar events in polar twilight.
        double sunrise = today.sunrise + method.sunriseAdjustment;
        if (sunrise <= fajr) sunrise = today.sunrise;
        double dhuhr = today.noon + method.dhuhrAdjustment;
        asr = Math.max(dhuhr + 1, asr + method.asrAdjustment);
        maghrib = Math.max(asr + 1, maghrib);
        isha = Math.max(maghrib + 1, isha);

        EnumMap<Prayer, ZonedDateTime> result = new EnumMap<>(Prayer.class);
        put(result, Prayer.FAJR, fajr, zone, offsets);
        put(result, Prayer.SUNRISE, sunrise, zone, offsets);
        put(result, Prayer.DHUHR, dhuhr, zone, offsets);
        put(result, Prayer.ASR, asr, zone, offsets);
        put(result, Prayer.MAGHRIB, maghrib, zone, offsets);
        put(result, Prayer.ISHA, isha, zone, offsets);
        return result;
    }

    public static boolean usesPolarEstimate(LocalDate date, double latitude, double longitude,
                                             ZoneId zone) {
        return new SolarDay(date, latitude, longitude, zone).estimated
                || new SolarDay(date.minusDays(1), latitude, longitude, zone).estimated
                || new SolarDay(date.plusDays(1), latitude, longitude, zone).estimated;
    }

    static Instant sunset(LocalDate day, double latitude, double longitude, ZoneId zone) {
        return Instant.ofEpochSecond(Math.round(new SolarDay(day, latitude, longitude, zone).sunset * 60));
    }

    static ZonedDateTime solarCrossing(LocalDate day, double latitude, double longitude, ZoneId zone,
                                       double altitude, boolean evening) {
        SolarDay solar = new SolarDay(day, latitude, longitude, zone);
        if (solar.estimated) return null;
        double minutes = solar.crossing(altitude, evening);
        return Double.isFinite(minutes) ? Instant.ofEpochSecond(Math.round(minutes * 60)).atZone(zone) : null;
    }

    // Moonsighting.com general shafaq model as parameterized by Adhan.
    // https://www.moonsighting.com/how-we.html
    private static double seasonalTwilight(LocalDate date, double latitude, double[] adjustments) {
        int solsticeOffset = latitude >= 0 ? 10 : (date.isLeapYear() ? -173 : -172);
        int seasonDay = Math.floorMod(date.getDayOfYear() + solsticeOffset, date.lengthOfYear());
        int segment = 0;
        while (seasonDay >= TWILIGHT_DAYS[segment + 1]) segment++;
        double fraction = (seasonDay - TWILIGHT_DAYS[segment])
                / (double) (TWILIGHT_DAYS[segment + 1] - TWILIGHT_DAYS[segment]);
        double delta = adjustments[segment] + fraction * (adjustments[segment + 1] - adjustments[segment]);
        return 75 + delta * Math.abs(latitude) / 55;
    }

    private static void put(Map<Prayer, ZonedDateTime> result, Prayer prayer, double minute,
                            ZoneId zone, Map<Prayer, Integer> offsets) {
        Integer offset = offsets.get(prayer);
        long roundedMinute = Math.round(minute) + (offset == null ? 0 : offset);
        result.put(prayer, Instant.ofEpochSecond(roundedMinute * 60).atZone(zone));
    }

    private static final class SolarDay {
        final double base;
        final double longitude;
        final double noon;
        final double sunrise;
        final double sunset;
        final double latitude;
        final boolean estimated;

        SolarDay(LocalDate day, double latitude, double longitude, ZoneId zone) {
            double utcMidnight = day.toEpochDay() * (double) DAY_MINUTES;
            double meanNoon = utcMidnight + 720 - longitude * 4;
            double localNoon = day.atTime(LocalTime.NOON).atZone(zone).toEpochSecond() / 60.0;
            // Near the Date Line, the UTC date of solar noon may differ from the local date.
            base = meanNoon + Math.round((localNoon - meanNoon) / DAY_MINUTES) * DAY_MINUTES;
            this.longitude = longitude;
            noon = base - new Sun(base).equationOfTime;
            double actualLatitude = Math.toRadians(latitude);
            double rise = crossing(HORIZON, false, actualLatitude, noon);
            double set = crossing(HORIZON, true, actualLatitude, noon);
            estimated = !Double.isFinite(rise) || !Double.isFinite(set) || set - rise < 60
                    || set - rise > DAY_MINUTES - 60;
            this.latitude = estimated ? Math.toRadians(Math.copySign(POLAR_REFERENCE_LATITUDE, latitude))
                    : actualLatitude;
            sunrise = estimated ? crossing(HORIZON, false, this.latitude, noon) : rise;
            sunset = estimated ? crossing(HORIZON, true, this.latitude, noon) : set;
        }

        double crossing(double altitude, boolean evening) {
            return crossing(altitude, evening, latitude, noon);
        }

        double afternoon(int shadowFactor) {
            double at = noon;
            // The added length is measured from the shortest shadow at solar noon.
            double noonZenith = Math.abs(latitude - new Sun(noon).declination);
            double altitude = Math.toDegrees(Math.atan(1 / (shadowFactor + Math.tan(noonZenith))));
            at = crossing(altitude, true, latitude, at);
            return Double.isFinite(at) ? at : (noon + sunset) / 2;
        }

        private double crossing(double altitude, boolean evening, double latitude, double estimate) {
            double at = estimate;
            for (int step = 0; step < 3; step++) {
                Sun sun = new Sun(at);
                double angle = (Math.sin(Math.toRadians(altitude)) - Math.sin(latitude)
                        * Math.sin(sun.declination)) / (Math.cos(latitude) * Math.cos(sun.declination));
                if (!Double.isFinite(angle) || Math.abs(angle) > 1) return Double.NaN;
                double difference = Math.toDegrees(Math.acos(angle)) * 4;
                at = base - sun.equationOfTime + (evening ? difference : -difference);
            }
            return at;
        }
    }

    // Meeus/NOAA apparent solar longitude, obliquity and equation of time.
    // https://gml.noaa.gov/grad/solcalc/calcdetails.html
    private static final class Sun {
        final double declination;
        final double equationOfTime;

        Sun(double epochMinutes) {
            double t = (epochMinutes / DAY_MINUTES - 10957.5) / 36525;
            double longitude = Math.toRadians((280.46646 + t * (36000.76983 + t * 0.0003032)) % 360);
            double anomaly = Math.toRadians((357.52911 + t * (35999.05029 - t * 0.0001537)) % 360);
            double eccentricity = 0.016708634 - t * (0.000042037 + t * 0.0000001267);
            double center = Math.sin(anomaly) * (1.914602 - t * (0.004817 + t * 0.000014))
                    + Math.sin(2 * anomaly) * (0.019993 - t * 0.000101)
                    + Math.sin(3 * anomaly) * 0.000289;
            double node = Math.toRadians(125.04 - 1934.136 * t);
            double apparentLongitude = longitude + Math.toRadians(center - 0.00569 - 0.00478 * Math.sin(node));
            double obliquity = 23 + (26 + (21.448 - t * (46.815 + t * (0.00059 - 0.001813 * t))) / 60) / 60;
            double tilt = Math.toRadians(obliquity + 0.00256 * Math.cos(node));
            double y = Math.pow(Math.tan(tilt / 2), 2);
            declination = Math.asin(Math.sin(tilt) * Math.sin(apparentLongitude));
            equationOfTime = 4 * Math.toDegrees(y * Math.sin(2 * longitude)
                    - 2 * eccentricity * Math.sin(anomaly)
                    + 4 * eccentricity * y * Math.sin(anomaly) * Math.cos(2 * longitude)
                    - y * y * Math.sin(4 * longitude) / 2
                    - 1.25 * eccentricity * eccentricity * Math.sin(2 * anomaly));
        }
    }
}
