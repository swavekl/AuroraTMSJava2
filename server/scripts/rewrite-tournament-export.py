#!/usr/bin/env python3
"""Create an import copy with destination-safe IDs and rewritten references."""

import argparse
import json
import re
import sys
from pathlib import Path


ID_TABLES = (
    "tournament",
    "tournamentevent",
    "tournamententry",
    "tournamentevententry",
    "team",
    "team_member",
    "doublespair",
    "drawitem",
    "matchcard",
    "matches",
    "umpirework",
    "playerstatus",
    "table_usage",
    "club",
)
NON_ID_TABLES = ("userprofileext",)

FOREIGN_KEYS = {
    "tournamentevent": {"tournament_fk": "tournament"},
    "tournamententry": {
        "tournament_fk": "tournament",
        "owning_tournament_entry_fk": "tournamententry",
    },
    "tournamentevententry": {
        "tournament_fk": "tournament",
        "tournament_entry_fk": "tournamententry",
        "tournament_event_fk": "tournamentevent",
        "team_fk": "team",
    },
    "team": {
        "tournament_event_fk": "tournamentevent",
        "payer_tournament_entry_fk": "tournamententry",
    },
    "team_member": {
        "team_fk": "team",
        "tournament_entry_fk": "tournamententry",
        "tournament_event_fk": "tournamentevent",
    },
    "doublespair": {
        "tournament_event_fk": "tournamentevent",
        # The production schema's physical column names omit the underscore
        # between player and A/B (for example, playeraevent_entry_fk).
        # Keep the underscored aliases too for exports from schemas that used
        # those names, so both forms get their event-entry IDs remapped.
        "playeraevent_entry_fk": "tournamentevententry",
        "playerbevent_entry_fk": "tournamentevententry",
        "player_a_event_entry_fk": "tournamentevententry",
        "player_b_event_entry_fk": "tournamentevententry",
    },
    "drawitem": {
        "event_fk": "tournamentevent",
        "team_fk": "team",
        "entry_id": "tournamententry",
        "doubles_pair_id": "doublespair",
    },
    "matchcard": {"event_fk": "tournamentevent"},
    "matches": {"match_card_fk": "matchcard"},
    "umpirework": {
        "match_fk": "matches",
        "event_fk": "tournamentevent",
        "tournament_fk": "tournament",
    },
    "playerstatus": {
        "tournament_id": "tournament",
        "event_id": "tournamentevent",
    },
    "table_usage": {
        "tournament_fk": "tournament",
        "match_card_fk": "matchcard",
    },
    "userprofileext": {"club_fk": "club"},
}

INSERT_RE = re.compile(
    r"^INSERT INTO `(?P<table>[^`]+)` \((?P<columns>[^)]*)\) VALUES \((?P<values>.*)\);$"
)
IDENTIFIER_RE = re.compile(r"`([^`]+)`")


def split_sql_values(text):
    values = []
    start = 0
    in_string = False
    index = 0
    while index < len(text):
        char = text[index]
        if in_string:
            if char == "\\":
                index += 2
                continue
            if char == "'":
                if index + 1 < len(text) and text[index + 1] == "'":
                    index += 2
                    continue
                in_string = False
        elif char == "'":
            in_string = True
        elif char == ",":
            values.append(text[start:index].strip())
            start = index + 1
        index += 1
    if in_string:
        raise ValueError("Unterminated string in INSERT values")
    values.append(text[start:].strip())
    return values


def mysql_string(token):
    token = token.strip()
    if token.upper() == "NULL":
        return None
    if len(token) < 2 or token[0] != "'" or token[-1] != "'":
        return token
    source = token[1:-1]
    result = []
    index = 0
    escapes = {"0": "\0", "b": "\b", "n": "\n", "r": "\r", "t": "\t", "Z": "\x1a"}
    while index < len(source):
        if source[index] == "\\" and index + 1 < len(source):
            next_char = source[index + 1]
            result.append(escapes.get(next_char, next_char))
            index += 2
        elif source[index] == "'" and index + 1 < len(source) and source[index + 1] == "'":
            result.append("'")
            index += 2
        else:
            result.append(source[index])
            index += 1
    return "".join(result)


def parse_insert(line):
    match = INSERT_RE.match(line)
    if not match:
        return None
    table = match.group("table")
    if table not in ID_TABLES and table not in NON_ID_TABLES:
        raise ValueError(f"Unexpected exported table: {table}")
    columns = IDENTIFIER_RE.findall(match.group("columns"))
    values = split_sql_values(match.group("values"))
    if len(columns) != len(values):
        raise ValueError(f"Column/value count differs for {table} INSERT")
    return {"table": table, "columns": columns, "values": values}


def row_dict(row):
    return dict(zip(row["columns"], row["values"]))


def integer_value(raw, field):
    value = mysql_string(raw)
    try:
        return int(value)
    except (TypeError, ValueError) as error:
        raise ValueError(f"Expected integer value for {field}, got {raw!r}") from error


def norm_name(value):
    return " ".join((value or "").split()).casefold()


def allocate_ids(rows, table, first_id):
    mapping = {}
    next_id = first_id
    for row in rows:
        if row["table"] != table:
            continue
        values = row_dict(row)
        source_id = integer_value(values["id"], f"{table}.id")
        if source_id in mapping:
            raise ValueError(f"Duplicate source primary key {table}.id={source_id}")
        mapping[source_id] = next_id
        next_id += 1
    return mapping, next_id


def build_mappings(rows, metadata, previous_manifest=None, allow_existing_entries=False):
    target_tournaments = metadata["tournaments"]
    source_tournament_rows = [row for row in rows if row["table"] == "tournament"]
    if len(source_tournament_rows) != 1:
        raise ValueError(f"Expected one tournament row, found {len(source_tournament_rows)}")
    source_tournament = row_dict(source_tournament_rows[0])
    source_tournament_id = integer_value(source_tournament["id"], "tournament.id")
    source_tournament_name = mysql_string(source_tournament["name"])

    previous_manifest = previous_manifest or {}
    previous_summary = previous_manifest.get("summary", {})
    previous_maps = previous_manifest.get("source_to_local_ids", {})
    if previous_summary.get("profiles_and_clubs_only"):
        raise ValueError("Cannot use a profiles-and-clubs-only mapping as the baseline for a full import.")
    if previous_manifest and (
        str(previous_summary.get("source_tournament_id")) != str(source_tournament_id)
        or norm_name(previous_summary.get("tournament_name")) != norm_name(source_tournament_name)
    ):
        raise ValueError("Saved ID map belongs to a different source tournament.")

    same_name = [t for t in target_tournaments if norm_name(t["name"]) == norm_name(source_tournament_name)]
    if len(same_name) > 1:
        raise ValueError(f"More than one local tournament is named {source_tournament_name!r}")
    prior_tournament_id = previous_maps.get("tournament", {}).get(str(source_tournament_id))
    if prior_tournament_id is not None:
        target_tournament_id = int(prior_tournament_id)
        mapped_tournament = [t for t in target_tournaments if int(t["id"]) == target_tournament_id]
        if mapped_tournament and norm_name(mapped_tournament[0]["name"]) != norm_name(source_tournament_name):
            raise ValueError(f"Saved local tournament ID {target_tournament_id} now belongs to another tournament.")
        if same_name and int(same_name[0]["id"]) != target_tournament_id:
            raise ValueError("Saved tournament ID map conflicts with the local tournament matched by name.")
        tournament_match = "reused saved ID map"
    elif same_name:
        target_tournament_id = int(same_name[0]["id"])
        if (not allow_existing_entries
                and int(metadata["tournament_entry_counts"].get(str(target_tournament_id), 0)) > 0):
            raise ValueError(
                f"Local tournament {source_tournament_name!r} already has entries and no saved full-import ID map was supplied. "
                "Refusing to guess mappings; reset this tournament's imported data or restore its original ID map."
            )
        tournament_match = "matched by name"
    else:
        target_tournament_id = int(metadata["max_ids"]["tournament"]) + 1
        tournament_match = "created with a new local ID"

    mappings = {
        table: {int(source): int(target) for source, target in values.items()}
        for table, values in previous_maps.items()
    }
    mappings.setdefault("tournament", {})[source_tournament_id] = target_tournament_id

    source_events = [row for row in rows if row["table"] == "tournamentevent"]
    target_events = [e for e in metadata["events"] if int(e["tournament_fk"]) == target_tournament_id]
    event_mapping = mappings.setdefault("tournamentevent", {})
    used_event_ids = set(event_mapping.values())
    if len(used_event_ids) != len(event_mapping):
        raise ValueError("Saved ID map assigns multiple events to the same local ID.")
    next_event_id = int(metadata["max_ids"]["tournamentevent"]) + 1
    for row in source_events:
        values = row_dict(row)
        source_id = integer_value(values["id"], "tournamentevent.id")
        name = mysql_string(values["name"])
        ordinal = integer_value(values["ordinal_number"], "tournamentevent.ordinal_number")
        day = integer_value(values["day"], "tournamentevent.day")
        candidates = [
            event for event in target_events
            if norm_name(event["name"]) == norm_name(name)
            and int(event["ordinal_number"]) == ordinal
            and int(event["day"]) == day
        ]
        prior_target = event_mapping.get(source_id)
        if prior_target is not None:
            target_id = int(prior_target)
            mapped_event = [event for event in metadata["events"] if int(event["id"]) == target_id]
            if mapped_event and (
                int(mapped_event[0]["tournament_fk"]) != target_tournament_id
                or norm_name(mapped_event[0]["name"]) != norm_name(name)
                or int(mapped_event[0]["ordinal_number"]) != ordinal
                or int(mapped_event[0]["day"]) != day
            ):
                raise ValueError(f"Saved local event ID {target_id} now belongs to another event.")
            if candidates and int(candidates[0]["id"]) != target_id:
                raise ValueError(f"Saved event map conflicts with the local event match for {name!r}.")
        elif len(candidates) > 1:
            raise ValueError(f"Ambiguous local event match for {name!r}, day {day}, ordinal {ordinal}")
        elif candidates:
            target_id = int(candidates[0]["id"])
        else:
            while next_event_id in used_event_ids:
                next_event_id += 1
            target_id = next_event_id
            next_event_id += 1
        if target_id in used_event_ids and event_mapping.get(source_id) != target_id:
            raise ValueError(f"Multiple source events map to local event ID {target_id}")
        event_mapping[source_id] = target_id
        used_event_ids.add(target_id)

    source_clubs = [row for row in rows if row["table"] == "club"]
    target_clubs = metadata.get("clubs", [])
    club_mapping = mappings.setdefault("club", {})
    used_club_ids = set(club_mapping.values())
    if len(used_club_ids) != len(club_mapping):
        raise ValueError("Saved ID map assigns multiple clubs to the same local ID.")
    next_club_id = int(metadata["max_ids"].get("club", 0)) + 1
    for row in source_clubs:
        values = row_dict(row)
        source_id = integer_value(values["id"], "club.id")
        source_key = (
            norm_name(mysql_string(values["club_name"])),
            norm_name(mysql_string(values.get("city", "NULL"))),
            norm_name(mysql_string(values.get("state", "NULL"))),
        )
        candidates = [
            club for club in target_clubs
            if (norm_name(club["club_name"]), norm_name(club.get("city", "")), norm_name(club.get("state", ""))) == source_key
        ]
        prior_target = club_mapping.get(source_id)
        if prior_target is not None:
            target_id = int(prior_target)
            mapped_club = [club for club in target_clubs if int(club["id"]) == target_id]
            if mapped_club and (
                norm_name(mapped_club[0]["club_name"]),
                norm_name(mapped_club[0].get("city", "")),
                norm_name(mapped_club[0].get("state", "")),
            ) != source_key:
                raise ValueError(f"Saved local club ID {target_id} now belongs to another club.")
            if not mapped_club and candidates:
                if len(candidates) > 1:
                    raise ValueError(f"Saved local club ID {target_id} is missing and the local match is ambiguous for {source_key!r}.")
                target_id = int(candidates[0]["id"])
        elif len(candidates) > 1:
            raise ValueError(f"Ambiguous local club match for {source_key!r}")
        elif candidates:
            target_id = int(candidates[0]["id"])
        else:
            while next_club_id in used_club_ids:
                next_club_id += 1
            target_id = next_club_id
            next_club_id += 1
        if target_id in used_club_ids and club_mapping.get(source_id) != target_id:
            raise ValueError(f"Multiple source clubs map to local club ID {target_id}")
        club_mapping[source_id] = target_id
        used_club_ids.add(target_id)

    for table in ID_TABLES:
        if table in ("tournament", "tournamentevent", "club"):
            continue
        table_mapping = mappings.setdefault(table, {})
        used_ids = set(table_mapping.values())
        next_id = int(metadata["max_ids"].get(table, 0)) + 1
        source_ids = set()
        for row in rows:
            if row["table"] != table:
                continue
            source_id = integer_value(row_dict(row)["id"], f"{table}.id")
            if source_id in source_ids:
                raise ValueError(f"Duplicate source primary key {table}.id={source_id}")
            source_ids.add(source_id)
            if source_id not in table_mapping:
                while next_id in used_ids:
                    next_id += 1
                table_mapping[source_id] = next_id
                used_ids.add(next_id)
                next_id += 1
        if len(set(table_mapping.values())) != len(table_mapping):
            raise ValueError(f"Saved ID map assigns multiple {table} rows to the same local ID.")

    return mappings, {
        "tournament_name": source_tournament_name,
        "source_tournament_id": source_tournament_id,
        "target_tournament_id": target_tournament_id,
        "tournament_match": tournament_match,
        "source_event_count": len(source_events),
        "source_club_count": len(source_clubs),
        "reused_saved_id_map": bool(previous_manifest),
    }


def rewrite_row(row, mappings):
    table = row["table"]
    values = row_dict(row)
    columns = row["columns"]
    if table in NON_ID_TABLES:
        if "club_fk" in columns:
            fk_index = columns.index("club_fk")
            raw_fk = row["values"][fk_index]
            if raw_fk.upper() != "NULL" and integer_value(raw_fk, "userprofileext.club_fk") != 0:
                source_club_id = integer_value(raw_fk, "userprofileext.club_fk")
                target_club_id = mappings["club"].get(source_club_id)
                if target_club_id is None:
                    raise ValueError(f"No ID mapping for userprofileext.club_fk={source_club_id} -> club")
                row_values = list(row["values"])
                row_values[fk_index] = str(target_club_id)
            else:
                row_values = list(row["values"])
        else:
            row_values = list(row["values"])
        quoted_columns = ", ".join(f"`{column}`" for column in columns)
        statement = f"INSERT INTO `{table}` ({quoted_columns}) VALUES ({', '.join(row_values)})"
        # profile_id is the primary key; membershipId is also unique. If this
        # Okta profile already exists locally, refresh its mapping in place.
        updates = [
            f"`{column}`=VALUES(`{column}`)"
            for column in columns
            if column != "profile_id"
        ]
        if not updates:
            raise ValueError("userprofileext export has no fields to upsert")
        return statement + " ON DUPLICATE KEY UPDATE " + ", ".join(updates) + ";"

    id_index = columns.index("id")
    source_id = integer_value(values["id"], f"{table}.id")
    new_values = list(row["values"])
    new_values[id_index] = str(mappings[table][source_id])

    for column, target_table in FOREIGN_KEYS.get(table, {}).items():
        if column not in columns:
            continue
        value_index = columns.index(column)
        raw = new_values[value_index]
        if raw.upper() == "NULL":
            continue
        number = integer_value(raw, f"{table}.{column}")
        if number == 0:
            continue
        target_id = mappings[target_table].get(number)
        if target_id is None:
            raise ValueError(f"No ID mapping for {table}.{column}={number} -> {target_table}")
        new_values[value_index] = str(target_id)

    # Session UUIDs are transient payment/cart credentials and are deliberately
    # not copied into the development database.
    for column in ("cart_session_id",):
        if column in columns:
            new_values[columns.index(column)] = "NULL"

    quoted_columns = ", ".join(f"`{column}`" for column in columns)
    statement = f"INSERT INTO `{table}` ({quoted_columns}) VALUES ({', '.join(new_values)})"
    if table in ID_TABLES:
        updates = [f"`{column}`=VALUES(`{column}`)" for column in columns if column != "id"]
        if updates:
            statement += " ON DUPLICATE KEY UPDATE " + ", ".join(updates)
        else:
            statement += " ON DUPLICATE KEY UPDATE `id`=VALUES(`id`)"
    return statement + ";"


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--input", required=True)
    parser.add_argument("--metadata", required=True)
    parser.add_argument("--output", required=True)
    parser.add_argument("--mapping", required=True)
    parser.add_argument("--previous-mapping")
    parser.add_argument("--profiles-and-clubs-only", action="store_true")
    args = parser.parse_args()

    input_path = Path(args.input)
    with input_path.open("r", encoding="utf-8-sig", newline="") as source:
        lines = source.readlines()
    rows = []
    parsed_by_line = {}
    for index, raw_line in enumerate(lines):
        line = raw_line.rstrip("\r\n")
        if line.startswith("INSERT INTO "):
            row = parse_insert(line)
            if row is None:
                raise ValueError(
                    "Only one-row mysqldump INSERT statements are supported. Re-export with --skip-extended-insert."
                )
            rows.append(row)
            parsed_by_line[index] = row

    metadata = json.loads(Path(args.metadata).read_text(encoding="utf-8"))
    previous_manifest = None
    if args.previous_mapping:
        previous_manifest = json.loads(Path(args.previous_mapping).read_text(encoding="utf-8"))
    mappings, summary = build_mappings(
        rows,
        metadata,
        previous_manifest=previous_manifest,
        allow_existing_entries=args.profiles_and_clubs_only,
    )
    if args.profiles_and_clubs_only:
        summary["profiles_and_clubs_only"] = True
    output_lines = []
    for index, raw_line in enumerate(lines):
        row = parsed_by_line.get(index)
        if row is None:
            output_lines.append(raw_line)
        elif args.profiles_and_clubs_only and row["table"] not in ("club", "userprofileext"):
            continue
        else:
            output_lines.append(rewrite_row(row, mappings) + "\n")

    Path(args.output).write_text("".join(output_lines), encoding="utf-8", newline="")
    manifest = {
        "summary": summary,
        "source_to_local_ids": {
            table: {str(source): int(target) for source, target in table_map.items()}
            for table, table_map in mappings.items()
        },
    }
    Path(args.mapping).write_text(json.dumps(manifest, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    print(json.dumps(summary, ensure_ascii=False))


if __name__ == "__main__":
    try:
        main()
    except Exception as error:  # surfaced to the calling import script
        print(f"Export rewrite failed: {error}", file=sys.stderr)
        sys.exit(2)
