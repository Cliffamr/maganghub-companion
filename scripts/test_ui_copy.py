from pathlib import Path
import unittest


class UiCopyTest(unittest.TestCase):
    def test_app_generated_survey_separator_has_no_em_dash(self):
        source = (Path(__file__).resolve().parents[1] / "app/src/main/java/dev/kalane/maganghub/SurveyActivity.kt").read_text()
        label = source.split("private fun label(row: JSONObject): String =", 1)[1].split("private fun showRow", 1)[0]
        self.assertNotIn('" — "', label, "Approved audit 8: replace app separator, never normalize provider text")


if __name__ == "__main__":
    unittest.main()
