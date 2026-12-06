package com.awqat.masjid;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.content.Intent;
import android.net.Uri;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;

import java.io.FileNotFoundException;
import java.nio.file.Files;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public final class InstalledApkShareTest {
    @Rule public final TemporaryFolder temp = new TemporaryFolder();

    @Test public void sharesTheInstalledBytesAndGrantsReadOnlyForTheCurrentVersion() throws Exception {
        var app = RuntimeEnvironment.getApplication();
        var info = app.getApplicationInfo();
        String originalSource = info.sourceDir;
        var fixture = temp.newFile("installed.apk");
        byte[] expected = {0x50, 0x4b, 0x03, 0x04, 12};
        Files.write(fixture.toPath(), expected);
        info.sourceDir = fixture.getAbsolutePath();
        try {
            String authority = app.getPackageName() + ".installed-apk";
            var provider = Robolectric.setupContentProvider(InstalledApkShare.class, authority);
            Intent share = InstalledApkShare.sendIntent(app);
            assertNotNull(share);
            assertEquals(Intent.ACTION_SEND, share.getAction());
            assertEquals(InstalledApkShare.MIME_TYPE, share.getType());
            assertTrue((share.getFlags() & Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0);
            Uri file = share.getParcelableExtra(Intent.EXTRA_STREAM, Uri.class);
            assertEquals(file, share.getClipData().getItemAt(0).getUri());
            assertEquals(authority, file.getAuthority());
            assertEquals(InstalledApkShare.MIME_TYPE, provider.getType(file));
            try (var metadata = provider.query(file, null, null, null, null)) {
                assertTrue(metadata.moveToFirst());
                assertTrue(file.getLastPathSegment().endsWith(".apk"));
                assertEquals(file.getLastPathSegment(), metadata.getString(metadata.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME)));
                assertEquals(expected.length, metadata.getLong(metadata.getColumnIndexOrThrow(OpenableColumns.SIZE)));
            }
            try (var stream = new ParcelFileDescriptor.AutoCloseInputStream(provider.openFile(file, "r"))) {
                assertArrayEquals(expected, stream.readAllBytes());
            }
            assertThrows(FileNotFoundException.class, () -> provider.openFile(file, "rw"));
            Uri wrong = file.buildUpon().appendPath("other").build();
            assertThrows(FileNotFoundException.class, () -> provider.openFile(wrong, "r"));
        } finally {
            info.sourceDir = originalSource;
        }
    }

    @Test public void splitInstallationIsNotSharedAsAnIncompleteApk() throws Exception {
        var app = RuntimeEnvironment.getApplication();
        var info = app.getApplicationInfo();
        String originalSource = info.sourceDir;
        String[] originalSplits = info.splitSourceDirs;
        try {
            info.sourceDir = temp.newFile("base.apk").getAbsolutePath();
            assertNotNull(InstalledApkShare.sendIntent(app));
            info.splitSourceDirs = new String[]{temp.newFile("split.apk").getAbsolutePath()};
            assertNull(InstalledApkShare.sendIntent(app));
        } finally {
            info.sourceDir = originalSource;
            info.splitSourceDirs = originalSplits;
        }
    }

    @Test public void shareMenuSendsAnUnversionedDirectDownloadLink() {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            new ReleaseActions(activity, activity.ui::showDialog).share();
            var menu = ShadowAlertDialog.getLatestAlertDialog().getListView();
            assertEquals(activity.getString(R.string.share_installer), menu.getAdapter().getItem(0));
            assertEquals(activity.getString(R.string.share_latest_link), menu.getAdapter().getItem(1));
            menu.performItemClick(menu.getAdapter().getView(1, null, menu), 1, menu.getItemIdAtPosition(1));
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            Intent chooser = Shadows.shadowOf(activity).getNextStartedActivity();
            assertNotNull(chooser);
            assertEquals(Intent.ACTION_CHOOSER, chooser.getAction());
            Intent share = chooser.getParcelableExtra(Intent.EXTRA_INTENT, Intent.class);
            assertNotNull(share);
            assertEquals(Intent.ACTION_SEND, share.getAction());
            assertEquals("text/plain", share.getType());
            assertEquals("https://github.com/itachitama2020/wa-aqimu-al-salah/releases/latest/download/wa-aqimu-al-salah.apk",
                    share.getStringExtra(Intent.EXTRA_TEXT));
            assertNull(share.getParcelableExtra(Intent.EXTRA_STREAM, Uri.class));
        }
    }
}
