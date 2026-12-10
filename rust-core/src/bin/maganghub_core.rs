use maganghub_core::evaluate_json;
use std::io::{self, Read};

fn main() {
    let mut input = String::new();
    if io::stdin().read_to_string(&mut input).is_err() {
        input.clear();
    }
    println!("{}", evaluate_json(&input));
}
