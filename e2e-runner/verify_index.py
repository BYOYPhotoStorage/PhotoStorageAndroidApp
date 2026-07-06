#!/usr/bin/env python3
"""Download the remote SQLite index and compare it with a pulled local uploads.db."""

from __future__ import annotations

import argparse
import logging
import os
import sqlite3
import sys
import tempfile
from pathlib import Path
from typing import Optional

import boto3
from botocore.config import Config
from dotenv import load_dotenv

load_dotenv()

DEFAULT_BUCKET = "test0307"
DEFAULT_REGION = "us-west-004"
DEFAULT_ENDPOINT_TEMPLATE = "https://s3.{region}.backblazeb2.com"
INDEX_KEY = "index/photo-storage-index.sqlite"

_logger = logging.getLogger("verify_index")


def _build_b2_endpoint(region: str) -> str:
    override = os.getenv("B2_ENDPOINT_URL")
    if override:
        return override
    return DEFAULT_ENDPOINT_TEMPLATE.format(region=region)


def _validate_credentials() -> tuple[str, str, str, str]:
    key_id = os.getenv("B2_KEY_ID")
    app_key = os.getenv("B2_APPLICATION_KEY")
    if not key_id or not app_key:
        raise SystemExit(
            "B2_KEY_ID and B2_APPLICATION_KEY must be set in the environment"
        )
    region = os.getenv("B2_REGION", DEFAULT_REGION)
    endpoint_url = _build_b2_endpoint(region)
    return key_id, app_key, region, endpoint_url


class S3BucketClient:
    def __init__(
        self,
        bucket: str,
        region: str,
        endpoint_url: str,
        key_id: str,
        app_key: str,
    ) -> None:
        self.bucket = bucket
        self._client = boto3.client(
            "s3",
            region_name=region,
            endpoint_url=endpoint_url,
            aws_access_key_id=key_id,
            aws_secret_access_key=app_key,
            config=Config(signature_version="s3v4"),
        )

    def download_index(self, dest: Path) -> None:
        self._client.download_file(self.bucket, INDEX_KEY, str(dest))


def _query_rows(db_path: Path, tags: list[str]) -> dict[str, dict[str, object]]:
    conn = sqlite3.connect(f"file:{db_path}?mode=ro", uri=True)
    conn.row_factory = sqlite3.Row

    conditions = " OR ".join(["filename LIKE ?"] * len(tags))
    params = [f"ps_test_{tag}_%" for tag in tags]

    cursor = conn.execute(
        "SELECT filename, status, local_present, cloud_deleted_at, "
        "photo_b2_path, thumbnail_b2_path "
        f"FROM uploads WHERE {conditions}",
        params,
    )
    rows = cursor.fetchall()
    conn.close()

    result: dict[str, dict[str, object]] = {}
    for row in rows:
        key = str(row["filename"])
        result[key] = {
            "filename": str(row["filename"]),
            "status": str(row["status"]),
            "local_present": int(row["local_present"]),
            "cloud_deleted_at": row["cloud_deleted_at"],
            "photo_b2_path": row["photo_b2_path"],
            "thumbnail_b2_path": row["thumbnail_b2_path"],
        }
    return result


def main(argv: Optional[list[str]] = None) -> int:
    parser = argparse.ArgumentParser(
        description="Download and verify the remote SQLite index against a local DB."
    )
    parser.add_argument(
        "--bucket",
        default=os.getenv("B2_UPLOAD_BUCKET", DEFAULT_BUCKET),
        help="Upload bucket (default: test0307 or $B2_UPLOAD_BUCKET)",
    )
    parser.add_argument(
        "--local-db",
        type=Path,
        help="Path to the pulled local uploads.db",
    )
    parser.add_argument(
        "--tag",
        action="append",
        help="Test tag to verify (may be given multiple times)",
    )
    parser.add_argument(
        "--download-only",
        action="store_true",
        help="Download the remote index and exit without comparing",
    )
    parser.add_argument(
        "--output",
        type=Path,
        help="Destination path when using --download-only",
    )
    parser.add_argument("--verbose", action="store_true", help="Enable debug logging")
    args = parser.parse_args(argv)

    if not args.download_only:
        if not args.local_db:
            parser.error("--local-db is required unless using --download-only")
        if not args.tag:
            parser.error("--tag is required unless using --download-only")

    level = logging.DEBUG if args.verbose else logging.INFO
    logging.basicConfig(level=level, format="%(levelname)s: %(message)s")

    if not args.download_only and not args.local_db.is_file():
        _logger.error("local database not found: %s", args.local_db)
        return 2

    try:
        key_id, app_key, region, endpoint_url = _validate_credentials()
    except SystemExit as exc:
        _logger.error(str(exc))
        return 2

    client = S3BucketClient(
        bucket=args.bucket,
        region=region,
        endpoint_url=endpoint_url,
        key_id=key_id,
        app_key=app_key,
    )

    with tempfile.TemporaryDirectory() as tmp_dir:
        remote_path = Path(tmp_dir) / "remote-index.sqlite"
        if args.download_only and args.output:
            remote_path = args.output

        try:
            _logger.info("downloading remote index s3://%s/%s", args.bucket, INDEX_KEY)
            client.download_index(remote_path)
        except Exception as exc:  # pylint: disable=broad-except
            _logger.exception("failed to download remote index: %s", exc)
            return 3

        if args.download_only:
            _logger.info("downloaded remote index to %s", remote_path)
            return 0

        try:
            local_rows = _query_rows(args.local_db, args.tag)
            remote_rows = _query_rows(remote_path, args.tag)
        except sqlite3.Error as exc:
            _logger.error("failed to query database: %s", exc)
            return 2

    _logger.info(
        "comparing %d local row(s) and %d remote row(s) for tag(s) %s",
        len(local_rows),
        len(remote_rows),
        ", ".join(args.tag),
    )

    errors: list[str] = []

    only_local = set(local_rows.keys()) - set(remote_rows.keys())
    only_remote = set(remote_rows.keys()) - set(local_rows.keys())

    for key in only_local:
        errors.append(f"only in local DB: {key}")
    for key in only_remote:
        errors.append(f"only in remote index: {key}")

    columns = (
        "status",
        "local_present",
        "cloud_deleted_at",
        "photo_b2_path",
        "thumbnail_b2_path",
    )

    for key in set(local_rows.keys()) & set(remote_rows.keys()):
        local = local_rows[key]
        remote = remote_rows[key]
        for col in columns:
            if local[col] != remote[col]:
                errors.append(
                    f"{key}: {col} differs (local={local[col]!r}, remote={remote[col]!r})"
                )

    if errors:
        _logger.error("remote index does not match local DB:")
        for err in errors:
            _logger.error("  - %s", err)
        return 1

    _logger.info("remote index matches local DB for tag(s) %s", ", ".join(args.tag))
    return 0


if __name__ == "__main__":
    sys.exit(main())
