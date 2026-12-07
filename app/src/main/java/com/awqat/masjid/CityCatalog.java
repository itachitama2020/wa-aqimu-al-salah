package com.awqat.masjid;

import java.time.ZoneId;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public final class CityCatalog {
    public static final class City {
        public final String name;
        public final String country;
        public final double latitude;
        public final double longitude;
        public final ZoneId zone;

        private City(String name, String country, double latitude, double longitude, String zone) {
            this.name = name;
            this.country = country;
            this.latitude = latitude;
            this.longitude = longitude;
            this.zone = ZoneId.of(zone);
        }

        @Override public String toString() {
            return name + "، " + country;
        }
    }

    public static final City DEFAULT = city("بغداد", "العراق", 33.3128, 44.3615, "Asia/Baghdad");

    public static final List<City> CITIES = Collections.unmodifiableList(Arrays.asList(
            DEFAULT,
            city("البصرة", "العراق", 30.5085, 47.7804, "Asia/Baghdad"),
            city("أم قصر", "العراق", 30.03620, 47.91951, "Asia/Baghdad"),
            city("الموصل", "العراق", 36.3489, 43.1577, "Asia/Baghdad"),
            city("أربيل", "العراق", 36.1911, 44.0092, "Asia/Baghdad"),
            city("النجف", "العراق", 32.0003, 44.3359, "Asia/Baghdad"),
            city("كربلاء", "العراق", 32.6160, 44.0249, "Asia/Baghdad"),
            city("السليمانية", "العراق", 35.5613, 45.4300, "Asia/Baghdad"),
            city("كركوك", "العراق", 35.4681, 44.3922, "Asia/Baghdad"),
            city("الرمادي", "العراق", 33.4258, 43.2992, "Asia/Baghdad"),
            city("الناصرية", "العراق", 31.0578, 46.2573, "Asia/Baghdad"),
            city("الحلة", "العراق", 32.4721, 44.4214, "Asia/Baghdad"),
            city("دهوك", "العراق", 36.8669, 42.9500, "Asia/Baghdad"),
            city("مكة المكرمة", "السعودية", 21.4225, 39.8262, "Asia/Riyadh"),
            city("المدينة المنورة", "السعودية", 24.4672, 39.6112, "Asia/Riyadh"),
            city("الرياض", "السعودية", 24.7136, 46.6753, "Asia/Riyadh"),
            city("جدة", "السعودية", 21.5433, 39.1728, "Asia/Riyadh"),
            city("الدمام", "السعودية", 26.4207, 50.0888, "Asia/Riyadh"),
            city("تبوك", "السعودية", 28.3998, 36.5715, "Asia/Riyadh"),
            city("أبها", "السعودية", 18.2164, 42.5053, "Asia/Riyadh"),
            city("جازان", "السعودية", 16.8892, 42.5511, "Asia/Riyadh"),
            city("القاهرة", "مصر", 30.0444, 31.2357, "Africa/Cairo"),
            city("الإسكندرية", "مصر", 31.2001, 29.9187, "Africa/Cairo"),
            city("أسوان", "مصر", 24.0889, 32.8998, "Africa/Cairo"),
            city("عمّان", "الأردن", 31.9539, 35.9106, "Asia/Amman"),
            city("القدس", "فلسطين", 31.7780, 35.2354, "Asia/Hebron"),
            city("رام الله", "فلسطين", 31.8996, 35.2042, "Asia/Hebron"),
            city("غزة", "فلسطين", 31.5017, 34.4668, "Asia/Gaza"),
            city("بيروت", "لبنان", 33.8938, 35.5018, "Asia/Beirut"),
            city("دمشق", "سوريا", 33.5138, 36.2765, "Asia/Damascus"),
            city("حلب", "سوريا", 36.2021, 37.1343, "Asia/Damascus"),
            city("الكويت", "الكويت", 29.3759, 47.9774, "Asia/Kuwait"),
            city("الدوحة", "قطر", 25.2854, 51.5310, "Asia/Qatar"),
            city("المنامة", "البحرين", 26.2285, 50.5860, "Asia/Bahrain"),
            city("أبوظبي", "الإمارات", 24.4539, 54.3773, "Asia/Dubai"),
            city("دبي", "الإمارات", 25.2048, 55.2708, "Asia/Dubai"),
            city("مسقط", "عُمان", 23.5880, 58.3829, "Asia/Muscat"),
            city("صنعاء", "اليمن", 15.3694, 44.1910, "Asia/Aden"),
            city("عدن", "اليمن", 12.7855, 45.0187, "Asia/Aden"),
            city("طرابلس", "ليبيا", 32.8872, 13.1913, "Africa/Tripoli"),
            city("تونس", "تونس", 36.8065, 10.1815, "Africa/Tunis"),
            city("الجزائر العاصمة", "الجزائر", 36.7538, 3.0588, "Africa/Algiers"),
            city("وهران", "الجزائر", 35.6971, -0.6308, "Africa/Algiers"),
            city("الرباط", "المغرب", 34.0209, -6.8417, "Africa/Casablanca"),
            city("الدار البيضاء", "المغرب", 33.5731, -7.5898, "Africa/Casablanca"),
            city("نواكشوط", "موريتانيا", 18.0735, -15.9582, "Africa/Nouakchott"),
            city("الخرطوم", "السودان", 15.5007, 32.5599, "Africa/Khartoum"),
            city("مقديشو", "الصومال", 2.0469, 45.3182, "Africa/Mogadishu"),
            city("جيبوتي", "جيبوتي", 11.5721, 43.1456, "Africa/Djibouti"),
            city("موروني", "جزر القمر", -11.7172, 43.2473, "Indian/Comoro"),
            city("داكار", "السنغال", 14.7167, -17.4677, "Africa/Dakar"),
            city("أبوجا", "نيجيريا", 9.0765, 7.3986, "Africa/Lagos"),
            city("كيب تاون", "جنوب أفريقيا", -33.9249, 18.4241, "Africa/Johannesburg"),
            city("إسطنبول", "تركيا", 41.0082, 28.9784, "Europe/Istanbul"),
            city("أنقرة", "تركيا", 39.9334, 32.8597, "Europe/Istanbul"),
            city("طهران", "إيران", 35.6892, 51.3890, "Asia/Tehran"),
            city("مشهد", "إيران", 36.2970, 59.6062, "Asia/Tehran"),
            city("باكو", "أذربيجان", 40.4093, 49.8671, "Asia/Baku"),
            city("أستانا", "كازاخستان", 51.1694, 71.4491, "Asia/Almaty"),
            city("طشقند", "أوزبكستان", 41.2995, 69.2401, "Asia/Tashkent"),
            city("كابل", "أفغانستان", 34.5553, 69.2075, "Asia/Kabul"),
            city("كراتشي", "باكستان", 24.8607, 67.0011, "Asia/Karachi"),
            city("إسلام آباد", "باكستان", 33.6844, 73.0479, "Asia/Karachi"),
            city("دكا", "بنغلاديش", 23.8103, 90.4125, "Asia/Dhaka"),
            city("نيودلهي", "الهند", 28.6139, 77.2090, "Asia/Kolkata"),
            city("كوالالمبور", "ماليزيا", 3.1390, 101.6869, "Asia/Kuala_Lumpur"),
            city("جاكرتا", "إندونيسيا", -6.1754, 106.8272, "Asia/Jakarta"),
            city("سنغافورة", "سنغافورة", 1.3521, 103.8198, "Asia/Singapore"),
            city("طوكيو", "اليابان", 35.6762, 139.6503, "Asia/Tokyo"),
            city("لندن", "المملكة المتحدة", 51.5072, -0.1276, "Europe/London"),
            city("مانشستر", "المملكة المتحدة", 53.4808, -2.2426, "Europe/London"),
            city("باريس", "فرنسا", 48.8566, 2.3522, "Europe/Paris"),
            city("برلين", "ألمانيا", 52.5200, 13.4050, "Europe/Berlin"),
            city("أمستردام", "هولندا", 52.3676, 4.9041, "Europe/Amsterdam"),
            city("بروكسل", "بلجيكا", 50.8503, 4.3517, "Europe/Brussels"),
            city("مدريد", "إسبانيا", 40.4168, -3.7038, "Europe/Madrid"),
            city("روما", "إيطاليا", 41.9028, 12.4964, "Europe/Rome"),
            city("ستوكهولم", "السويد", 59.3293, 18.0686, "Europe/Stockholm"),
            city("أوسلو", "النرويج", 59.9139, 10.7522, "Europe/Oslo"),
            city("ترومسو", "النرويج", 69.6492, 18.9553, "Europe/Oslo"),
            city("هلسنكي", "فنلندا", 60.1699, 24.9384, "Europe/Helsinki"),
            city("سراييفو", "البوسنة والهرسك", 43.8563, 18.4131, "Europe/Sarajevo"),
            city("تيرانا", "ألبانيا", 41.3275, 19.8187, "Europe/Tirane"),
            city("موسكو", "روسيا", 55.7558, 37.6173, "Europe/Moscow"),
            city("نيويورك", "الولايات المتحدة", 40.7128, -74.0060, "America/New_York"),
            city("شيكاغو", "الولايات المتحدة", 41.8781, -87.6298, "America/Chicago"),
            city("لوس أنجلوس", "الولايات المتحدة", 34.0522, -118.2437, "America/Los_Angeles"),
            city("تورونتو", "كندا", 43.6532, -79.3832, "America/Toronto"),
            city("مونتريال", "كندا", 45.5019, -73.5674, "America/Toronto"),
            city("ساو باولو", "البرازيل", -23.5505, -46.6333, "America/Sao_Paulo"),
            city("سيدني", "أستراليا", -33.8688, 151.2093, "Australia/Sydney"),
            city("ملبورن", "أستراليا", -37.8136, 144.9631, "Australia/Melbourne"),
            city("أوكلاند", "نيوزيلندا", -36.8485, 174.7633, "Pacific/Auckland")
    ));

    private CityCatalog() {}

    private static City city(String name, String country, double latitude, double longitude, String zone) {
        return new City(name, country, latitude, longitude, zone);
    }
}
