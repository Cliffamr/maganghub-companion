use maganghub_core::evaluate_json;
use serde_json::Value;

fn input(home: &str, minute: i64) -> String {
    input_today("2026-12-10", home, minute)
}

fn input_today(today: &str, home: &str, minute: i64) -> String {
    format!(
        r#"{{"today":"{today}","minute_of_day":{minute},"now_ms":1000000,"checked_at_ms":1000000,"http_status":200,"home_json":{home:?},"enabled":true,"alarm_enabled":true,"start_minute":480,"end_minute":1439,"snooze_until_ms":0}}"#
    )
}

fn home(date: &str, attendance: bool, off_day: bool, holiday: bool) -> String {
    format!(
        r#"{{"data":{{"date":"{date}","has_attendance":{attendance},"is_scheduled_off_day":{off_day},"is_holiday":{holiday}}}}}"#
    )
}

fn output(raw: &str) -> Value {
    serde_json::from_str(raw).unwrap()
}

#[test]
fn fresh_valid_pending_response_reminds_inside_window() {
    let input = input(&home("2026-12-10", false, false, false), 480);
    let output = output(&evaluate_json(&input));
    assert_eq!(output["status"], "pending");
    assert_eq!(output["reason"], "confirmed");
    assert_eq!(output["remind"], true);
    assert_eq!(output["alarm"], false);
    assert_eq!(output["cancel_today"], false);
    assert_eq!(output["alarm_minute"], 1409);
    assert_eq!(output["interval_minutes"], 30);
}

#[test]
fn attendance_and_off_day_cancel_only_current_day() {
    for (attendance, off_day, holiday, status) in [
        (true, false, false, "complete"),
        (false, true, false, "off_day"),
        (false, false, true, "off_day"),
    ] {
        let result = output(&evaluate_json(&input(
            &home("2026-12-10", attendance, off_day, holiday),
            900,
        )));
        assert_eq!(result["status"], status);
        assert_eq!(result["cancel_today"], true);
        assert_eq!(result["remind"], false);
        assert_eq!(result["alarm"], false);
    }
}

#[test]
fn critical_alarm_is_only_23_29_through_23_58() {
    for (minute, alarm) in [(1408, false), (1409, true), (1438, true), (1439, false)] {
        let result = output(&evaluate_json(&input(
            &home("2026-12-10", false, false, false),
            minute,
        )));
        assert_eq!(result["alarm"], alarm, "minute {minute}");
    }
}

#[test]
fn window_snooze_and_disabled_settings_suppress_notifications() {
    let before_start = output(&evaluate_json(&input(
        &home("2026-12-10", false, false, false),
        479,
    )));
    assert_eq!(before_start["remind"], false);

    let mut snoozed = input(&home("2026-12-10", false, false, false), 900);
    snoozed = snoozed.replace("\"snooze_until_ms\":0", "\"snooze_until_ms\":1000001");
    let snoozed = output(&evaluate_json(&snoozed));
    assert_eq!(snoozed["status"], "pending");
    assert_eq!(snoozed["remind"], false);
    assert_eq!(snoozed["alarm"], false);

    let disabled = input(&home("2026-12-10", false, false, false), 900)
        .replace("\"enabled\":true", "\"enabled\":false");
    let disabled = output(&evaluate_json(&disabled));
    assert_eq!(disabled["status"], "pending");
    assert_eq!(disabled["remind"], false);
    assert_eq!(disabled["alarm"], false);

    let overnight = input(&home("2026-12-10", false, false, false), 900).replace(
        "\"start_minute\":480,\"end_minute\":1439",
        "\"start_minute\":1200,\"end_minute\":60",
    );
    let overnight = output(&evaluate_json(&overnight));
    assert_eq!(overnight["status"], "unknown");
    assert_eq!(overnight["reason"], "schema");
}

#[test]
fn malformed_date_calendar_types_and_http_are_safe_unknown() {
    for bad_date in [
        "2026-02-29",
        "2026-13-01",
        "2026-1-01",
        "2026-12-10T00:00:00",
    ] {
        let bad = input(&home(bad_date, false, false, false), 900);
        let result = output(&evaluate_json(&bad));
        assert_eq!(result["status"], "unknown");
        assert_eq!(result["remind"], false);
        assert_eq!(result["alarm"], false);
    }
    let mismatched = output(&evaluate_json(&input(
        &home("2026-12-09", false, false, false),
        900,
    )));
    assert_eq!(mismatched["reason"], "date");

    let auth = output(&evaluate_json(
        &input(&home("2026-12-10", false, false, false), 900)
            .replace("\"http_status\":200", "\"http_status\":401"),
    ));
    assert_eq!(auth["status"], "unknown");
    assert_eq!(auth["reason"], "auth");

    let mut schema_input: Value =
        serde_json::from_str(&input(&home("2026-12-10", false, false, false), 900)).unwrap();
    schema_input["home_json"] = serde_json::json!(
        r#"{"data":{"date":"2026-12-10","has_attendance":"false","is_scheduled_off_day":false,"is_holiday":false}}"#
    );
    let schema = output(&evaluate_json(&schema_input.to_string()));
    assert_eq!(schema["reason"], "schema");
}

#[test]
fn stale_and_future_checked_results_are_unknown() {
    let mut stale_input: Value =
        serde_json::from_str(&input(&home("2026-12-10", false, false, false), 900)).unwrap();
    stale_input["now_ms"] = serde_json::json!(3700001);
    stale_input["checked_at_ms"] = serde_json::json!(0);
    let stale = stale_input.to_string();
    assert_eq!(output(&evaluate_json(&stale))["reason"], "stale");

    stale_input["now_ms"] = serde_json::json!(2700000);
    let exactly_fresh = stale_input.to_string();
    assert_eq!(output(&evaluate_json(&exactly_fresh))["status"], "pending");

    stale_input["now_ms"] = serde_json::json!(1000000);

    let mut future_input: Value =
        serde_json::from_str(&input(&home("2026-12-10", false, false, false), 900)).unwrap();
    future_input["checked_at_ms"] = serde_json::json!(1000001);
    let future = future_input.to_string();
    assert_eq!(output(&evaluate_json(&future))["reason"], "stale");
    assert_eq!(output(&evaluate_json(&future))["remind"], false);
}

#[test]
fn stale_same_day_terminal_state_still_cancels_but_prior_day_does_not() {
    let mut complete_input: Value =
        serde_json::from_str(&input(&home("2026-12-10", true, false, false), 1409)).unwrap();
    complete_input["now_ms"] = serde_json::json!(3700001);
    complete_input["checked_at_ms"] = serde_json::json!(0);
    let complete = output(&evaluate_json(&complete_input.to_string()));
    assert_eq!(complete["status"], "complete");
    assert_eq!(complete["cancel_today"], true);
    assert_eq!(complete["remind"], false);
    assert_eq!(complete["alarm"], false);

    let mut off_day_input: Value =
        serde_json::from_str(&input(&home("2026-12-10", false, true, false), 1409)).unwrap();
    off_day_input["now_ms"] = serde_json::json!(3700001);
    off_day_input["checked_at_ms"] = serde_json::json!(0);
    let off_day = output(&evaluate_json(&off_day_input.to_string()));
    assert_eq!(off_day["status"], "off_day");
    assert_eq!(off_day["cancel_today"], true);
    assert_eq!(off_day["remind"], false);
    assert_eq!(off_day["alarm"], false);

    let prior_day = output(&evaluate_json(&input_today(
        "2026-12-10",
        &home("2026-12-09", true, false, false),
        1409,
    )));
    assert_eq!(prior_day["status"], "unknown");
    assert_eq!(prior_day["cancel_today"], false);
}

#[test]
fn leap_day_is_valid_and_missing_required_fields_are_not_trusted() {
    let leap = input_today("2024-02-29", &home("2024-02-29", false, false, false), 900);
    assert_eq!(output(&evaluate_json(&leap))["status"], "pending");

    let missing =
        input(&home("2026-12-10", false, false, false), 900).replace(",\"snooze_until_ms\":0", "");
    assert_eq!(output(&evaluate_json(&missing))["status"], "unknown");
}
