package com.awqat.masjid;

import android.content.res.Resources;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** The bundled Arabic edition of Fortress of the Muslim and its chapter references. */
final class HisnAlMuslim {
    private static final String SOURCE = "https://github.com/asellam/HisnElMuslim/blob/";
    private static List<DhikrCatalog.Entry> bundled;

    private HisnAlMuslim() {}

    static synchronized List<DhikrCatalog.Entry> entries(Resources resources) {
        if (bundled == null) {
            try {
                bundled = read(resources);
            } catch (IOException | JSONException | IllegalArgumentException invalid) {
                Log.e("HisnAlMuslim", "Unable to open the bundled collection", invalid);
                return Collections.emptyList();
            }
        }
        return bundled;
    }

    private static List<DhikrCatalog.Entry> read(Resources resources) throws IOException, JSONException {
        JSONObject book;
        try (var reader = new InputStreamReader(resources.openRawResource(R.raw.hisn_al_muslim),
                StandardCharsets.UTF_8)) {
            char[] buffer = new char[4096];
            StringBuilder data = new StringBuilder();
            for (int count; (count = reader.read(buffer)) != -1;) data.append(buffer, 0, count);
            book = new JSONObject(data.toString());
        }
        String source = SOURCE + book.getString("revision") + "/hisn.json#L";
        List<DhikrCatalog.Entry> result = new ArrayList<>();
        JSONArray chapters = book.getJSONArray("chapters");
        for (int chapterIndex = 0; chapterIndex < chapters.length(); chapterIndex++) {
            JSONArray chapter = chapters.getJSONArray(chapterIndex);
            String title = chapter.getString(0);
            String english = chapter.getString(1);
            var categories = Collections.singleton(DhikrCatalog.Category.valueOf(chapter.getString(2)));
            String link = source + chapter.getInt(3);
            JSONArray rows = chapter.getJSONArray(4);
            for (int entryIndex = 0; entryIndex < rows.length(); entryIndex++) {
                JSONArray entry = rows.getJSONArray(entryIndex);
                String id = "hisn-" + (chapterIndex + 1) + "-" + (entryIndex + 1);
                String suffix = rows.length() == 1 ? "" : " · " + (entryIndex + 1);
                result.add(new DhikrCatalog.Entry(id, title + suffix, english + suffix, entry.getString(0),
                        "", "", entry.getInt(1), entry.getString(2), link, categories));
            }
        }
        return Collections.unmodifiableList(result);
    }
}
