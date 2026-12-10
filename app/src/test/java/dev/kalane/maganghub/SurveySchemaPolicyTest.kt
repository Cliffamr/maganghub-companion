package dev.kalane.maganghub

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** SurveyJS subset verified with synthetic schemas only; unknown rules fail closed. */
class SurveySchemaPolicyTest {
    private fun policy(schema: String): Any {
        val type = try { Class.forName("dev.kalane.maganghub.SurveySchemaPolicy") }
        catch (_: ClassNotFoundException) { fail("SurveySchemaPolicy belum diimplementasikan"); error("unreachable") }
        return type.getDeclaredConstructor(JSONObject::class.java).apply { isAccessible = true }.newInstance(JSONObject(schema))
    }
    @Suppress("UNCHECKED_CAST") private fun issues(p: Any) = p.javaClass.getMethod("getIssues").invoke(p) as List<String>
    @Suppress("UNCHECKED_CAST") private fun validate(p: Any, answers: String) = p.javaClass.getMethod("validate", JSONObject::class.java).invoke(p, JSONObject(answers)) as List<String>
    private fun answers(p: Any, value: String) = p.javaClass.getMethod("answers", JSONObject::class.java).invoke(p, JSONObject(value)) as JSONObject
    @Test fun pagesPanelsCommonControlsPreserveQuestionNamesAndChoiceValues() {
        val p = policy("""{"locale":"id","pages":[{"name":"p1","elements":[{"type":"panel","name":"panel","elements":[
          {"type":"text","name":"note","isRequired":true,"minLength":2,"maxLength":5},
          {"type":"comment","name":"comment"},
          {"type":"radiogroup","name":"radio","choices":[{"value":7,"text":"Tujuh"}]},
          {"type":"dropdown","name":"drop","choices":["a","b"]},
          {"type":"checkbox","name":"checks","choices":["x","y"],"minSelectedChoices":1,"maxSelectedChoices":2},
          {"type":"rating","name":"rate","rateMin":1,"rateMax":5,"rateStep":2},
          {"type":"boolean","name":"yes"}]}]}]}""")
        assertTrue(issues(p).toString(), issues(p).isEmpty())
        val data = """{"note":"OK","radio":7,"drop":"b","checks":["x"],"rate":3,"yes":false}"""
        assertTrue(validate(p, data).toString(), validate(p, data).isEmpty())
        assertEquals(7, answers(p, data).get("radio")); assertEquals(false, answers(p, data).get("yes"))
    }
    @Test fun requiredBoundsChoicesAndUnknownAnswersAreValidated() {
        val p = policy("""{"elements":[{"type":"text","name":"text","isRequired":true,"minLength":2,"maxLength":3},
          {"type":"checkbox","name":"pick","choices":["x","y"],"minSelectedChoices":1,"maxSelectedChoices":1},
          {"type":"rating","name":"rate"},{"type":"boolean","name":"bool"}]}""")
        for (data in listOf("{}", """{"text":"x"}""", """{"text":"long"}""", """{"text":"ok","pick":["z"]}""",
            """{"text":"ok","pick":["x","x"]}""", """{"text":"ok","pick":["x","y"]}""", """{"text":"ok","rate":6}""",
            """{"text":"ok","bool":"false"}""", """{"text":"ok","unknown":1}""")) assertFalse(data, validate(p, data).isEmpty())
    }
    @Test fun simpleTypedConditionsDriveVisibilityEnablementAndRequiredState() {
        val p = policy("""{"elements":[{"type":"boolean","name":"gate"},
          {"type":"text","name":"note","visibleIf":"{gate} = true","requiredIf":"{gate} = true"},
          {"type":"text","name":"optional","enableIf":"{gate} = false"}]}""")
        assertTrue(issues(p).toString(), issues(p).isEmpty())
        assertTrue(validate(p, """{"gate":false}""").isEmpty())
        assertFalse(validate(p, """{"gate":true}""").isEmpty())
        assertTrue(validate(p, """{"gate":true,"note":"yes"}""").isEmpty())
        assertFalse(answers(p, """{"gate":false,"note":"hidden"}""").has("note"))
        assertFalse(validate(p, """{"gate":true,"note":"yes","optional":"disabled"}""").isEmpty())
    }
    @Test fun unsupportedRulesAnywhereBlockWholeFormEvenInInvisibleBranches() {
        val schemas = listOf(
            """{"elements":[{"type":"matrix","name":"x","visible":false}]}""",
            """{"elements":[{"type":"text","name":"x","validators":[{"type":"regex"}]}]}""",
            """{"elements":[{"type":"dropdown","name":"x","choicesByUrl":{"url":"https://invalid.example"}}]}""",
            """{"elements":[{"type":"text","name":"x","visibleIf":"{missing} = true"}]}""",
            """{"elements":[{"type":"text","name":"x","visibleIf":"runScript()"}]}""",
            """{"elements":[{"type":"text","name":"x","defaultValue":"hidden-default"}]}""",
            """{"calculatedValues":[{"name":"x","expression":"1+1"}],"elements":[]}""",
            """{"elements":[{"type":"text","name":"x"},{"type":"text","name":"x"}]}""",
            """{"elements":[{"type":"text","name":"x","inputType":"date"}]}""",
            """{"elements":[{"type":"text","name":"x","title":{"default":"Localized"}}]}""",
            """{"pages":[],"elements":[]}""",
            """{"elements":[{"type":"text","name":"a","visibleIf":"{b} = true"},{"type":"boolean","name":"b","visible":false}]}"""
        )
        for (schema in schemas) {
            val p = policy(schema)
            assertFalse(schema, issues(p).isEmpty())
            assertFalse(schema, validate(p, "{}").isEmpty())
        }
    }
}
