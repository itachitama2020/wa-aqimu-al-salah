package com.awqat.masjid;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;
import android.os.Build;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowPackageManager;

import java.io.File;
import java.io.IOException;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, manifest = Config.NONE)
public class UpdateApkTest {
    private static final String PACKAGE_NAME = "com.awqat.update.test";
    private static final String EXPECTED_VERSION = "1.0.8";

    @Rule public final TemporaryFolder storage = new TemporaryFolder();

    private PackageManager packages;
    private ShadowPackageManager shadow;
    private File archive;
    private Signature releaseSigner;
    private Signature otherSigner;

    @Before public void setUp() throws IOException {
        packages = RuntimeEnvironment.getApplication().getPackageManager();
        shadow = shadowOf(packages);
        archive = storage.newFile("update.apk");
        releaseSigner = new Signature(new byte[]{1});
        otherSigner = new Signature(new byte[]{2});
        shadow.installPackage(packageInfo(PACKAGE_NAME, "1.0.7", 15, releaseSigner));
    }

    @Test public void acceptsMatchingNewReleaseAndRejectsMissingArchive() throws Exception {
        assertFalse(matches());
        stage(packageInfo(PACKAGE_NAME, EXPECTED_VERSION, 16, releaseSigner));
        assertTrue(matches());
    }

    @Test public void rejectsOtherPackageWrongVersionAndNonIncreasingVersionCode() throws Exception {
        stage(packageInfo("com.other.app", EXPECTED_VERSION, 16, releaseSigner));
        assertFalse(matches());
        stage(packageInfo(PACKAGE_NAME, "1.0.9", 16, releaseSigner));
        assertFalse(matches());
        stage(packageInfo(PACKAGE_NAME, EXPECTED_VERSION, 15, releaseSigner));
        assertFalse(matches());
        stage(packageInfo(PACKAGE_NAME, EXPECTED_VERSION, 14, releaseSigner));
        assertFalse(matches());
    }

    @Test public void rejectsAnotherSignerUnsignedArchiveOrPastMatchingSigner() throws Exception {
        stage(packageInfo(PACKAGE_NAME, EXPECTED_VERSION, 16, otherSigner));
        assertFalse(matches());
        stage(packageInfo(PACKAGE_NAME, EXPECTED_VERSION, 16));
        assertFalse(matches());
        PackageInfo rotated = packageInfo(PACKAGE_NAME, EXPECTED_VERSION, 16, otherSigner);
        shadowOf(rotated.signingInfo).setPastSigningCertificates(new Signature[]{releaseSigner, otherSigner});
        stage(rotated);
        assertFalse(matches());
    }

    @Test public void comparesTheEntireSignerSetRegardlessOfOrder() throws Exception {
        shadow.installPackage(packageInfo(PACKAGE_NAME, "1.0.7", 15, releaseSigner, otherSigner));
        stage(packageInfo(PACKAGE_NAME, EXPECTED_VERSION, 16, otherSigner, releaseSigner));
        assertTrue(matches());
        stage(packageInfo(PACKAGE_NAME, EXPECTED_VERSION, 16, releaseSigner));
        assertFalse(matches());
    }

    @Test @Config(sdk = 26)
    public void verifiesTheLegacySignatureAndVersionCode() throws Exception {
        stage(packageInfo(PACKAGE_NAME, EXPECTED_VERSION, 16, releaseSigner));
        assertTrue(matches());
        stage(packageInfo(PACKAGE_NAME, EXPECTED_VERSION, 14, releaseSigner));
        assertFalse(matches());
        stage(packageInfo(PACKAGE_NAME, EXPECTED_VERSION, 16, otherSigner));
        assertFalse(matches());
    }

    private boolean matches() throws PackageManager.NameNotFoundException {
        return UpdateApk.verify(packages, PACKAGE_NAME, archive, EXPECTED_VERSION) == UpdateApk.Verification.VALID;
    }

    private void stage(PackageInfo info) {
        shadow.setPackageArchiveInfo(archive.getAbsolutePath(), info);
    }

    @SuppressWarnings("deprecation")
    private static PackageInfo packageInfo(String name, String version, int code, Signature... signers) {
        PackageInfo info = new PackageInfo();
        info.packageName = name;
        info.versionName = version;
        if (Build.VERSION.SDK_INT >= 28) {
            info.setLongVersionCode(code);
            info.signingInfo = new SigningInfo();
            shadowOf(info.signingInfo).setSignatures(signers);
        } else {
            info.versionCode = code;
            info.signatures = signers;
        }
        return info;
    }
}
