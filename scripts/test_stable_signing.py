"""Static RED/GREEN contracts; real signing and update-in-place still require CI/device proof."""
import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]


class StableSigningTest(unittest.TestCase):
    def test_release_has_explicit_stable_signer_and_missing_secret_is_not_debug_fallback(self):
        source = (ROOT / "app/build.gradle.kts").read_text()
        for value in ["MAGANG_SIGNING_STORE_FILE", "MAGANG_SIGNING_STORE_PASSWORD",
                      "MAGANG_SIGNING_KEY_ALIAS", "MAGANG_SIGNING_KEY_PASSWORD"]:
            self.assertIn(value, source)
        self.assertIn('signingConfig = signingConfigs.getByName("stable")', source)
        self.assertIn("Release signing credentials are required", source)

    def test_ci_publishes_release_apk_and_does_not_upload_the_keystore(self):
        workflow = (ROOT / ".github/workflows/android.yml").read_text()
        self.assertIn("MAGANG_RELEASE_KEYSTORE_BASE64", workflow)
        self.assertIn("assembleRelease", workflow)
        self.assertIn("app/build/outputs/apk/release/*.apk", workflow)
        self.assertNotIn("app/build/outputs/apk/**/*.apk", workflow)
        self.assertIn("apksigner", workflow)
        self.assertIn("SIGNING-CERTIFICATE.txt", workflow)
        self.assertNotIn("path: ${{ runner.temp }}", workflow)

    def test_template_draft_and_secrets_are_not_android_cloud_backups(self):
        manifest = (ROOT / "app/src/main/AndroidManifest.xml").read_text()
        self.assertIn('android:allowBackup="false"', manifest)
        self.assertIn('android:fullBackupContent="false"', manifest)
        self.assertIn('android:usesCleartextTraffic="false"', manifest)


if __name__ == "__main__":
    unittest.main()
