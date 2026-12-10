//! Native status evaluation for the MagangHub Companion.
//!
//! This crate does not perform network access and never logs or stores input.

use jni::objects::{JClass, JString};
use jni::sys::jstring;
use jni::JNIEnv;
use serde_json::{json, Value};
use std::panic::{catch_unwind, AssertUnwindSafe};

const FRESH_MS: u64 = 45 * 60 * 1000;
const ALARM_MINUTE: i64 = 1409;

/// Evaluate one complete contract input. Invalid or untrusted input is safe unknown JSON.
pub fn evaluate_json(input: &str) -> String {
    match catch_unwind(AssertUnwindSafe(|| evaluate(input))) {
        Ok(output) => output,
        Err(_) => unknown("schema"),
    }
}

fn evaluate(input: &str) -> String {
    if input.len() > 1_000_000 {
        return unknown("schema");
    }

    let root: Value = match serde_json::from_str(input) {
        Ok(value) => value,
        Err(_) => return unknown("schema"),
    };
    let object = match root.as_object() {
        Some(object) => object,
        None => return unknown("schema"),
    };

    let today = match object.get("today").and_then(Value::as_str) {
        Some(value) if valid_date(value) => value,
        _ => return unknown("date"),
    };
    let minute = match integer(object.get("minute_of_day")) {
        Some(value) if (0..=1439).contains(&value) => value,
        _ => return unknown("schema"),
    };
    let now_ms = match nonnegative(object.get("now_ms")) {
        Some(value) => value,
        None => return unknown("schema"),
    };
    let checked_at_ms = match nonnegative(object.get("checked_at_ms")) {
        Some(value) => value,
        None => return unknown("schema"),
    };
    if checked_at_ms > now_ms {
        return unknown("stale");
    }
    let http_status = match integer(object.get("http_status")) {
        Some(value) => value,
        None => return unknown("schema"),
    };
    let home_json = match object.get("home_json").and_then(Value::as_str) {
        Some(value) if value.len() <= 500_000 => value,
        _ => return unknown("schema"),
    };
    let enabled = match object.get("enabled").and_then(Value::as_bool) {
        Some(value) => value,
        None => return unknown("schema"),
    };
    let alarm_enabled = match object.get("alarm_enabled").and_then(Value::as_bool) {
        Some(value) => value,
        None => return unknown("schema"),
    };
    let start_minute = match optional_minute(object.get("start_minute"), 480) {
        Some(value) => value,
        None => return unknown("schema"),
    };
    let end_minute = match optional_minute(object.get("end_minute"), 1439) {
        Some(value) => value,
        None => return unknown("schema"),
    };
    if end_minute < start_minute {
        return unknown("schema");
    }
    let snooze_until_ms = match nonnegative(object.get("snooze_until_ms")) {
        Some(value) => value,
        None => return unknown("schema"),
    };

    if http_status != 200 {
        return unknown(if http_status == 401 || http_status == 403 {
            "auth"
        } else {
            "network"
        });
    }

    let home: Value = match serde_json::from_str(home_json) {
        Ok(value) => value,
        Err(_) => return unknown("schema"),
    };
    let data = match home.get("data").and_then(Value::as_object) {
        Some(value) => value,
        None => return unknown("schema"),
    };
    let response_date = match data.get("date").and_then(Value::as_str) {
        Some(value) if valid_date(value) => value,
        _ => return unknown("date"),
    };
    if response_date != today {
        return unknown("date");
    }
    let has_attendance = match data.get("has_attendance").and_then(Value::as_bool) {
        Some(value) => value,
        None => return unknown("schema"),
    };
    let is_scheduled_off_day = match data.get("is_scheduled_off_day").and_then(Value::as_bool) {
        Some(value) => value,
        None => return unknown("schema"),
    };
    let is_holiday = match data.get("is_holiday").and_then(Value::as_bool) {
        Some(value) => value,
        None => return unknown("schema"),
    };

    if !has_attendance && !is_scheduled_off_day && !is_holiday && now_ms - checked_at_ms > FRESH_MS
    {
        return unknown("stale");
    }

    let (status, cancel_today) = if has_attendance {
        ("complete", true)
    } else if is_scheduled_off_day || is_holiday {
        ("off_day", true)
    } else {
        ("pending", false)
    };
    let pending = status == "pending";
    let snoozed = snooze_until_ms > now_ms;
    let remind = enabled && pending && minute >= start_minute && minute <= end_minute && !snoozed;
    let alarm =
        enabled && alarm_enabled && pending && (ALARM_MINUTE..=1438).contains(&minute) && !snoozed;

    serde_json::to_string(&json!({
        "status": status,
        "reason": "confirmed",
        "remind": remind,
        "alarm": alarm,
        "cancel_today": cancel_today,
        "alarm_minute": ALARM_MINUTE,
        "interval_minutes": 30,
    }))
    .unwrap_or_else(|_| unknown("schema"))
}

fn unknown(reason: &str) -> String {
    // These constants are contract output, not user or server data.
    serde_json::to_string(&json!({
        "status": "unknown",
        "reason": reason,
        "remind": false,
        "alarm": false,
        "cancel_today": false,
        "alarm_minute": ALARM_MINUTE,
        "interval_minutes": 30,
    }))
    .unwrap_or_else(|_| {
        "{\"status\":\"unknown\",\"reason\":\"schema\",\"remind\":false,\"alarm\":false,\"cancel_today\":false,\"alarm_minute\":1409,\"interval_minutes\":30}".to_owned()
    })
}

fn integer(value: Option<&Value>) -> Option<i64> {
    value.and_then(Value::as_i64)
}

fn nonnegative(value: Option<&Value>) -> Option<u64> {
    value.and_then(Value::as_u64)
}

fn optional_minute(value: Option<&Value>, default: i64) -> Option<i64> {
    match value {
        None => Some(default),
        Some(value) => integer(Some(value)).filter(|minute| (0..=1439).contains(minute)),
    }
}

fn valid_date(value: &str) -> bool {
    let bytes = value.as_bytes();
    if bytes.len() != 10
        || bytes[4] != b'-'
        || bytes[7] != b'-'
        || !bytes
            .iter()
            .enumerate()
            .all(|(index, byte)| index == 4 || index == 7 || byte.is_ascii_digit())
    {
        return false;
    }
    let year = u32::from(bytes[0] - b'0') * 1000
        + u32::from(bytes[1] - b'0') * 100
        + u32::from(bytes[2] - b'0') * 10
        + u32::from(bytes[3] - b'0');
    let month = u32::from(bytes[5] - b'0') * 10 + u32::from(bytes[6] - b'0');
    let day = u32::from(bytes[8] - b'0') * 10 + u32::from(bytes[9] - b'0');
    if year == 0 || !(1..=12).contains(&month) || day == 0 {
        return false;
    }
    let days = match month {
        2 if year % 400 == 0 || (year % 4 == 0 && year % 100 != 0) => 29,
        2 => 28,
        4 | 6 | 9 | 11 => 30,
        _ => 31,
    };
    day <= days
}

/// JNI entrypoint used by `dev.kalane.maganghub.RustCore.evaluate`.
#[no_mangle]
pub extern "system" fn Java_dev_kalane_maganghub_RustCore_evaluate(
    mut env: JNIEnv,
    _class: JClass,
    input: JString,
) -> jstring {
    let result = catch_unwind(AssertUnwindSafe(|| {
        let input = match env.get_string(&input) {
            Ok(value) => value.to_string_lossy().into_owned(),
            Err(_) => {
                let _ = env.exception_clear();
                return unknown("schema");
            }
        };
        evaluate_json(&input)
    }))
    .unwrap_or_else(|_| unknown("schema"));

    match env.new_string(result) {
        Ok(value) => value.into_raw(),
        Err(_) => {
            let _ = env.exception_clear();
            std::ptr::null_mut()
        }
    }
}
