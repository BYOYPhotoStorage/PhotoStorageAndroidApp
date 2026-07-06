#!/usr/bin/env python3
"""Verify the state of rows in a pulled uploads.db for a given test tag."""

from __future__ import annotations

import argparse
import logging
import sqlite3
import sys
from pathlib import Path
from typing import Optional

_logger = logging.getLogger("verify_db")


def _parse_bool(value: str | None) -> bool | None:
    if value is None:
        return None
    lowered = value.lower()
    if lowered in ("true", "1", "yes"):
        return True
    if lowered in ("false", "0", "no"):
        return False
    raise argparse.ArgumentTypeError(f"expected boolean, got {value!r}")


def main(argv: Optional[list[str]] = None) -> int:
    parser = argparse.ArgumentParser(
        description="Verify uploads.db rows for a test tag."
    )
    parser.add_argument("--db", required=True, type=Path, help="Path to pulled uploads.db")
    parser.add_argument("--tag", required=True, help="Test tag")
    parser.add_argument(
        "--expect-count", type=int, help="Expected number of matching rows"
    )
    parser.add_argument(
        "--expect-local-present",
        type=_parse_bool,
        help="Expected local_present value (true/false)",
    )
    parser.add_argument(
        "--expect-status",
        help="Expected status value (e.g. uploaded, cloud_deleted)",
    )
    parser.add_argument(
        "--expect-cloud-deleted",
        action="store_true",
        help="Expect cloud_deleted_at to be non-null",
    )
    parser.add_argument("--verbose", action="store_true", help="Enable debug logging")
    args = parser.parse_args(argv)

    level = logging.DEBUG if args.verbose else logging.INFO
    logging.basicConfig(level=level, format="%(levelname)s: %(message)s")

    if not args.db.is_file():
        _logger.error("database not found: %s", args.db)
        return 2

    pattern = f"ps_test_{args.tag}_%"

    try:
        conn = sqlite3.connect(f"file:{args.db}?mode=ro", uri=True)
        conn.row_factory = sqlite3.Row
        cursor = conn.execute(
            "SELECT filename, status, local_present, cloud_deleted_at "
            "FROM uploads WHERE filename LIKE ?",
            (pattern,),
        )
        rows = cursor.fetchall()
        conn.close()
    except sqlite3.Error as exc:
        _logger.error("failed to query database: %s", exc)
        return 2

    _logger.info("found %d row(s) matching tag %s", len(rows), args.tag)
    for row in rows:
        _logger.debug(
            "  %s | status=%s | local_present=%s | cloud_deleted_at=%s",
            row["filename"],
            row["status"],
            row["local_present"],
            row["cloud_deleted_at"],
        )

    errors: list[str] = []

    if args.expect_count is not None and len(rows) != args.expect_count:
        errors.append(
            f"expected {args.expect_count} rows, found {len(rows)}"
        )

    for row in rows:
        filename = row["filename"]
        status = row["status"]
        local_present = bool(row["local_present"])
        cloud_deleted_at = row["cloud_deleted_at"]

        if args.expect_status is not None and status != args.expect_status:
            errors.append(
                f"{filename}: expected status={args.expect_status}, got {status}"
            )

        if args.expect_local_present is not None:
            expected_lp = 1 if args.expect_local_present else 0
            if row["local_present"] != expected_lp:
                errors.append(
                    f"{filename}: expected local_present={args.expect_local_present}, "
                    f"got {local_present}"
                )

        if args.expect_cloud_deleted and cloud_deleted_at is None:
            errors.append(f"{filename}: expected cloud_deleted_at to be set")

    if errors:
        _logger.error("verification failed for tag %s:", args.tag)
        for err in errors:
            _logger.error("  - %s", err)
        return 1

    _logger.info("verification passed for tag %s", args.tag)
    return 0


if __name__ == "__main__":
    sys.exit(main())
