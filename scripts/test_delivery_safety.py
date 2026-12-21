from pathlib import Path
import unittest
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
ANDROID = '{http://schemas.android.com/apk/res/android}'


class DeliverySafetyTest(unittest.TestCase):
    def test_manifest_disables_cleartext_and_backups(self):
        app = ET.parse(ROOT/'app/src/main/AndroidManifest.xml').getroot().find('application')
        self.assertEqual('false', app.get(ANDROID+'usesCleartextTraffic'))
        self.assertEqual('false', app.get(ANDROID+'allowBackup'))
        self.assertEqual('false', app.get(ANDROID+'fullBackupContent'))
        self.assertEqual('@xml/data_extraction_rules', app.get(ANDROID+'dataExtractionRules'))

    def test_only_launcher_activity_and_system_bound_widget_are_exported(self):
        app = ET.parse(ROOT/'app/src/main/AndroidManifest.xml').getroot().find('application')
        exported = {element.get(ANDROID+'name'): element for element in app if element.get(ANDROID+'exported') == 'true'}
        self.assertEqual({'.MainActivity', '.StatusWidget'}, set(exported))
        widget = exported['.StatusWidget']
        self.assertEqual('android.permission.BIND_APPWIDGET', widget.get(ANDROID+'permission'))
        self.assertEqual(['android.appwidget.action.APPWIDGET_UPDATE'], [a.get(ANDROID+'name') for a in widget.iter('action')])
        info = ET.parse(ROOT/'app/src/main/res/xml/status_widget_info.xml').getroot()
        self.assertEqual('@mipmap/ic_launcher', info.get(ANDROID+'previewImage'))

    def test_launcher_shortcuts_route_through_exported_main_activity(self):
        main = next(a for a in ET.parse(ROOT/'app/src/main/AndroidManifest.xml').getroot().find('application') if a.get(ANDROID+'name') == '.MainActivity')
        self.assertEqual(['@xml/shortcuts'], [m.get(ANDROID+'resource') for m in main.findall('meta-data') if m.get(ANDROID+'name') == 'android.app.shortcuts'])
        shortcuts = ET.parse(ROOT/'app/src/main/res/xml/shortcuts.xml').getroot().findall('shortcut')
        self.assertEqual(['attendance', 'history', 'ai'], [s.get(ANDROID+'shortcutId') for s in shortcuts])
        for shortcut in shortcuts:
            intent = shortcut.find('intent')
            self.assertEqual('dev.kalane.maganghub', intent.get(ANDROID+'targetPackage'))
            self.assertEqual('dev.kalane.maganghub.MainActivity', intent.get(ANDROID+'targetClass'))
            self.assertEqual([shortcut.get(ANDROID+'shortcutId')], [e.get(ANDROID+'value') for e in intent.findall('extra') if e.get(ANDROID+'name') == 'shortcut'])

    def test_work_foreground_service_typed_location_and_private(self):
        app = ET.parse(ROOT/'app/src/main/AndroidManifest.xml').getroot().find('application')
        service = next(s for s in app.findall('service') if s.get(ANDROID+'name') == 'androidx.work.impl.foreground.SystemForegroundService')
        self.assertEqual('location', service.get(ANDROID+'foregroundServiceType'))
        self.assertEqual('false', service.get(ANDROID+'exported'))

    def test_stable_release_only_promotes_an_accepted_test_apk(self):
        flow = (ROOT/'.github/workflows/release.yml').read_text()
        self.assertIn('needs device_accepted (YYYY-MM-DD)', flow)
        self.assertIn('Stable needs the published ${TAG}-test release', flow)
        self.assertIn('APK differs from ${TAG}-test', flow)
        self.assertIn('gh release edit "${TAG}-test" --repo "$REPO" --prerelease=false --latest', flow)
        self.assertNotIn('gh release create "$TAG" --repo "$REPO" --target "$BUILT_SHA" --latest', flow)

    def test_every_backup_domain_excluded_on_both_paths(self):
        root = ET.parse(ROOT/'app/src/main/res/xml/data_extraction_rules.xml').getroot()
        expected = {'root', 'file', 'database', 'sharedpref', 'external', 'device_root', 'device_file', 'device_database', 'device_sharedpref'}
        for element in root:
            self.assertEqual(expected, {child.get('domain') for child in element.findall('exclude')})
            self.assertTrue(all(child.get('path') == '.' for child in element.findall('exclude')))

    def test_dangerous_alarm_shortcuts_not_requested(self):
        root = ET.parse(ROOT/'app/src/main/AndroidManifest.xml').getroot()
        permissions = {element.get(ANDROID+'name') for element in root.findall('uses-permission')}
        self.assertFalse(permissions & {'android.permission.SYSTEM_ALERT_WINDOW', 'android.permission.ACCESS_NOTIFICATION_POLICY', 'android.permission.USE_FULL_SCREEN_INTENT', 'android.permission.USE_EXACT_ALARM'})

    def test_updater_is_private_and_only_requests_install_prompt(self):
        root = ET.parse(ROOT/'app/src/main/AndroidManifest.xml').getroot()
        receiver = next(r for r in root.find('application').findall('receiver') if r.get(ANDROID+'name') == '.UpdateInstallReceiver')
        self.assertEqual('false', receiver.get(ANDROID+'exported'))
        self.assertIsNone(receiver.find('intent-filter'))
        permissions = {element.get(ANDROID+'name') for element in root.findall('uses-permission')}
        self.assertIn('android.permission.REQUEST_INSTALL_PACKAGES', permissions)
        self.assertFalse(permissions & {'android.permission.INSTALL_PACKAGES', 'android.permission.DELETE_PACKAGES', 'android.permission.REQUEST_DELETE_PACKAGES', 'android.permission.UPDATE_PACKAGES_WITHOUT_USER_ACTION'})
        source = (ROOT/'app/src/main/java/dev/kalane/maganghub/Updates.kt').read_text()
        self.assertIn('"https://api.github.com/repos/Cliffamr/maganghub-companion/releases?per_page=15"', source)
        self.assertIn('"https://github.com/Cliffamr/maganghub-companion/releases/download/"', source)
        self.assertIn('USER_ACTION_REQUIRED', source)
        self.assertNotIn('Authorization', source)

    def test_no_session_or_password_files_tracked(self):
        import subprocess
        tracked = subprocess.check_output(['git','ls-files','-z'],cwd=ROOT).decode().split('\0')
        forbidden = {'.env','local.properties','debug.keystore','session.json','credentials.json'}
        self.assertFalse([name for name in tracked if Path(name).name in forbidden])


if __name__ == '__main__':
    unittest.main()
