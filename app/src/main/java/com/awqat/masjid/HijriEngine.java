package com.awqat.masjid;

import android.icu.util.IslamicCalendar;
import android.icu.util.TimeZone;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class HijriEngine {
    private static final String[] MONTHS = {
            "محرم", "صفر", "ربيع الأول", "ربيع الآخر", "جمادى الأولى", "جمادى الآخرة",
            "رجب", "شعبان", "رمضان", "شوال", "ذو القعدة", "ذو الحجة"
    };

    public enum Calendar {
        SAUDI("السعودية · أم القرى", IslamicCalendar.CalculationType.ISLAMIC_UMALQURA,
                "تقويم أم القرى المدني المدمج في أندرويد. قد يختلف إعلان ثبوت الهلال."),
        IRAQ("العراق", 33.3128, 44.3615, "Asia/Baghdad"),
        EGYPT("مصر", 30.0444, 31.2357, "Africa/Cairo"),
        UAE("الإمارات", 24.4539, 54.3773, "Asia/Dubai"),
        KUWAIT("الكويت", 29.3759, 47.9774, "Asia/Kuwait"),
        QATAR("قطر", 25.2854, 51.5310, "Asia/Qatar"),
        OMAN("عُمان", 23.5880, 58.3829, "Asia/Muscat"),
        BAHRAIN("البحرين", 26.2285, 50.5860, "Asia/Bahrain"),
        JORDAN("الأردن", 31.9539, 35.9106, "Asia/Amman"),
        PALESTINE("فلسطين", 31.8996, 35.2042, "Asia/Hebron"),
        LEBANON("لبنان", 33.8938, 35.5018, "Asia/Beirut"),
        SYRIA("سوريا", 33.5138, 36.2765, "Asia/Damascus"),
        YEMEN("اليمن", 15.3694, 44.1910, "Asia/Aden"),
        MOROCCO("المغرب", 34.0209, -6.8417, "Africa/Casablanca"),
        ALGERIA("الجزائر", 36.7538, 3.0588, "Africa/Algiers"),
        TUNISIA("تونس", 36.8065, 10.1815, "Africa/Tunis"),
        LIBYA("ليبيا", 32.8872, 13.1913, "Africa/Tripoli"),
        MAURITANIA("موريتانيا", 18.0735, -15.9582, "Africa/Nouakchott"),
        SUDAN("السودان", 15.5007, 32.5599, "Africa/Khartoum"),
        SOMALIA("الصومال", 2.0469, 45.3182, "Africa/Mogadishu"),
        DJIBOUTI("جيبوتي", 11.5721, 43.1456, "Africa/Djibouti"),
        COMOROS("جزر القمر", -11.7172, 43.2473, "Indian/Comoro"),
        TURKEY("تركيا", 39.9334, 32.8597, "Europe/Istanbul"),
        IRAN("إيران", 35.6892, 51.3890, "Asia/Tehran"),
        AZERBAIJAN("أذربيجان", 40.4093, 49.8671, "Asia/Baku"),
        KAZAKHSTAN("كازاخستان", 51.1694, 71.4491, "Asia/Almaty"),
        UZBEKISTAN("أوزبكستان", 41.2995, 69.2401, "Asia/Tashkent"),
        TURKMENISTAN("تركمانستان", 37.9601, 58.3261, "Asia/Ashgabat"),
        KYRGYZSTAN("قيرغيزستان", 42.8746, 74.5698, "Asia/Bishkek"),
        TAJIKISTAN("طاجيكستان", 38.5598, 68.7870, "Asia/Dushanbe"),
        AFGHANISTAN("أفغانستان", 34.5553, 69.2075, "Asia/Kabul"),
        PAKISTAN("باكستان", 33.6844, 73.0479, "Asia/Karachi"),
        BANGLADESH("بنغلاديش", 23.8103, 90.4125, "Asia/Dhaka"),
        MALDIVES("المالديف", 4.1755, 73.5093, "Indian/Maldives"),
        MALAYSIA("ماليزيا", 3.1390, 101.6869, "Asia/Kuala_Lumpur", 3, 6.4),
        INDONESIA("إندونيسيا", -6.1754, 106.8272, "Asia/Jakarta", 3, 6.4),
        BRUNEI("بروناي", 4.9031, 114.9398, "Asia/Brunei", 3, 6.4),
        SINGAPORE("سنغافورة", 1.3521, 103.8198, "Asia/Singapore", 3, 6.4),
        ALBANIA("ألبانيا", 41.3275, 19.8187, "Europe/Tirane"),
        BOSNIA("البوسنة والهرسك", 43.8563, 18.4131, "Europe/Sarajevo"),
        KOSOVO("كوسوفو", 42.6629, 21.1655, "Europe/Belgrade"),
        SENEGAL("السنغال", 14.7167, -17.4677, "Africa/Dakar"),
        MALI("مالي", 12.6392, -8.0029, "Africa/Bamako"),
        NIGER("النيجر", 13.5116, 2.1254, "Africa/Niamey"),
        NIGERIA("نيجيريا", 9.0765, 7.3986, "Africa/Lagos"),
        CHAD("تشاد", 12.1348, 15.0557, "Africa/Ndjamena"),
        BURKINA_FASO("بوركينا فاسو", 12.3714, -1.5197, "Africa/Ouagadougou"),
        GUINEA("غينيا", 9.6412, -13.5784, "Africa/Conakry"),
        SIERRA_LEONE("سيراليون", 8.4657, -13.2317, "Africa/Freetown"),
        GAMBIA("غامبيا", 13.4549, -16.5790, "Africa/Banjul"),
        GUINEA_BISSAU("غينيا بيساو", 11.8636, -15.5977, "Africa/Bissau"),
        IVORY_COAST("ساحل العاج", 6.8276, -5.2893, "Africa/Abidjan"),
        BENIN("بنين", 6.4969, 2.6289, "Africa/Porto-Novo"),
        TOGO("توغو", 6.1725, 1.2314, "Africa/Lome"),
        CAMEROON("الكاميرون", 3.8480, 11.5021, "Africa/Douala"),
        GABON("الغابون", 0.4162, 9.4673, "Africa/Libreville"),
        UGANDA("أوغندا", 0.3476, 32.5825, "Africa/Kampala"),
        MOZAMBIQUE("موزمبيق", -25.9692, 32.5732, "Africa/Maputo"),
        GUYANA("غيانا", 6.8013, -58.1551, "America/Guyana"),
        SURINAME("سورينام", 5.8520, -55.2038, "America/Paramaribo"),
        ASTRONOMICAL("محاكاة فلكية عامة", IslamicCalendar.CalculationType.ISLAMIC,
                "محاكاة للحركة القمرية دون ربطها ببلد محدد."),
        CIVIL("الحساب الهجري الجدولي", IslamicCalendar.CalculationType.ISLAMIC_CIVIL,
                "حساب هجري دوري بالشهور ذات ٢٩ أو ٣٠ يومًا.");

        public final String label;
        public final String description;
        private final IslamicCalendar.CalculationType type;
        private final LocalCrescent site;

        Calendar(String label, IslamicCalendar.CalculationType type, String description) {
            this.label = label;
            this.type = type;
            this.description = description;
            this.site = null;
        }

        Calendar(String label, double lat, double lng, String zone) {
            this(label, lat, lng, zone, 5, 8);
        }

        Calendar(String label, double lat, double lng, String zone, double altitude, double elongation) {
            this.label = label + " · تقديري";
            this.type = IslamicCalendar.CalculationType.ISLAMIC_CIVIL;
            this.description = "تقدير لإمكان رؤية الهلال قرب العاصمة. قد يختلف عن إعلان البلد.";
            this.site = new LocalCrescent(lat, lng, ZoneId.of(zone), altitude, elongation);
        }
    }

    public static final class Date {
        public final int year;
        public final int month;
        public final int day;
        public final String monthLabel;

        private Date(int year, int month, int day) {
            this.year = year;
            this.month = month;
            this.day = day;
            this.monthLabel = monthLabel(month);
        }

        @Override public String toString() {
            return day + " " + monthLabel + " " + year + " هـ";
        }
    }

    private HijriEngine() {}

    public static String monthLabel(int month) {
        return MONTHS[month - 1];
    }

    public static Date date(LocalDate date, Calendar calendar, int adjustment) {
        LocalDate shifted = date.plusDays(adjustment);
        if (calendar.site != null) {
            Date estimated = calendar.site.lunarDate(shifted);
            if (estimated != null) return estimated;
        }
        IslamicCalendar source = icu(calendar);
        source.setTimeInMillis(shifted.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli());
        return new Date(source.get(IslamicCalendar.YEAR), source.get(IslamicCalendar.MONTH) + 1,
                source.get(IslamicCalendar.DAY_OF_MONTH));
    }

    public static LocalDate gregorian(int year, int month, int day, Calendar calendar, int adjustment) {
        if (year < 1 || month < 1 || month > 12 || day < 1 || day > 30) return null;
        if (calendar.site != null && year >= LocalCrescent.FIRST_YEAR && year <= LocalCrescent.LAST_YEAR) {
            LocalDate estimated = calendar.site.solarDate(year, month, day);
            return estimated == null ? null : estimated.minusDays(adjustment);
        }
        IslamicCalendar source = icu(calendar);
        source.clear();
        source.setLenient(false);
        source.set(year, month - 1, day);
        try {
            return LocalDate.ofEpochDay(Math.floorDiv(source.getTimeInMillis(), 86_400_000L))
                    .minusDays(adjustment);
        } catch (IllegalArgumentException invalidDate) {
            return null;
        }
    }

    public static boolean isLastDayOfMonth(LocalDate date, Calendar calendar, int adjustment) {
        return date(date.plusDays(1), calendar, adjustment).day == 1;
    }

    private static IslamicCalendar icu(Calendar calendar) {
        IslamicCalendar source = new IslamicCalendar(TimeZone.getTimeZone("UTC"));
        source.setCalculationType(calendar.type);
        return source;
    }

    private static final class LocalCrescent {
        static final int FIRST_YEAR = 1300;
        static final int LAST_YEAR = 1600;
        private static final int MONTH_COUNT = (LAST_YEAR - FIRST_YEAR + 1) * 12;
        private static final int FIRST_EPOCH_DAY = (int) LocalDate.of(1882, 11, 12).toEpochDay();

        private final double latitude;
        private final double longitude;
        private final ZoneId zone;
        private final double minimumAltitude;
        private final double minimumElongation;
        private final List<Integer> starts = new ArrayList<>();

        LocalCrescent(double latitude, double longitude, ZoneId zone,
                      double minimumAltitude, double minimumElongation) {
            this.latitude = latitude;
            this.longitude = longitude;
            this.zone = zone;
            this.minimumAltitude = minimumAltitude;
            this.minimumElongation = minimumElongation;
            starts.add(FIRST_EPOCH_DAY);
        }

        synchronized Date lunarDate(LocalDate date) {
            long epochDay = date.toEpochDay();
            if (epochDay < FIRST_EPOCH_DAY || epochDay >= FIRST_EPOCH_DAY + MONTH_COUNT * 30L) {
                return null;
            }
            while (starts.size() <= MONTH_COUNT && starts.get(starts.size() - 1) <= epochDay) {
                appendMonth();
            }
            int monthIndex = Collections.binarySearch(starts, (int) epochDay);
            if (monthIndex < 0) monthIndex = -monthIndex - 2;
            if (monthIndex == MONTH_COUNT) return null;
            return new Date(FIRST_YEAR + monthIndex / 12, monthIndex % 12 + 1,
                    (int) (epochDay - starts.get(monthIndex) + 1));
        }

        synchronized LocalDate solarDate(int year, int month, int day) {
            int monthIndex = (year - FIRST_YEAR) * 12 + month - 1;
            while (starts.size() <= monthIndex + 1) appendMonth();
            int target = starts.get(monthIndex) + day - 1;
            return target < starts.get(monthIndex + 1) ? LocalDate.ofEpochDay(target) : null;
        }

        private void appendMonth() {
            int start = starts.get(starts.size() - 1);
            // Test the 29th evening; if visibility is unlikely, complete 30 days.
            LocalDate evening = LocalDate.ofEpochDay(start + 28L);
            long sunset = PrayerEngine.sunset(evening, latitude, longitude, zone).getEpochSecond();
            starts.add(start + (visibleAt(sunset) ? 29 : 30));
        }

        private boolean visibleAt(long epochSecond) {
            MoonEngine.Sky sky = new MoonEngine.Sky(epochSecond);
            double separation = ((sky.moonLongitude - sky.sunLongitude) % 360 + 360) % 360;
            if (separation > 90) return false;
            double elongation = Math.toDegrees(Math.acos(cos(sky.moonLatitude) * cos(separation)));
            if (elongation < minimumElongation) return false;

            double equatorialX = cos(sky.moonLatitude) * cos(sky.moonLongitude);
            double equatorialY = cos(sky.tilt) * cos(sky.moonLatitude) * sin(sky.moonLongitude)
                    - sin(sky.tilt) * sin(sky.moonLatitude);
            double equatorialZ = sin(sky.tilt) * cos(sky.moonLatitude) * sin(sky.moonLongitude)
                    + cos(sky.tilt) * sin(sky.moonLatitude);
            double ra = Math.toDegrees(Math.atan2(equatorialY, equatorialX));
            double dec = Math.toDegrees(Math.asin(equatorialZ));
            double altitude = Math.toDegrees(Math.asin(sin(latitude) * sin(dec)
                    + cos(latitude) * cos(dec) * cos(sky.sidereal + longitude - ra)));
            double topocentricAltitude = altitude - sky.parallax * cos(altitude);
            // Apply refraction near the horizon for a sea-level observer.
            if (topocentricAltitude < 0) return false;
            double refraction = 1.02 / Math.tan(Math.toRadians(topocentricAltitude
                    + 10.3 / (topocentricAltitude + 5.11))) / 60;
            return topocentricAltitude + refraction >= minimumAltitude;
        }

        private static double sin(double degrees) {
            return Math.sin(Math.toRadians(degrees % 360));
        }

        private static double cos(double degrees) {
            return Math.cos(Math.toRadians(degrees % 360));
        }
    }
}
