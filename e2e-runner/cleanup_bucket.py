#!/usr/bin/env python3
"""Delete test media objects from the upload B2 bucket."""

from __future__ import annotations

import argparse
import logging
import os
import re
import sys
from pathlib import Path
from typing import Iterator, Optional

import boto3
from botocore.config import Config
from botocore.exceptions import ClientError
from dotenv import load_dotenv

load_dotenv()

DEFAULT_BUCKET = "test0307"
DEFAULT_REGION = "us-west-004"
DEFAULT_ENDPOINT_TEMPLATE = "https://s3.{region}.backblazeb2.com"
PREFIXES = ["photos/", "videos/", "thumbnails/"]
EMPTY_PREFIXES = ["photos/", "videos/", "thumbnails/", "index/"]
DELETE_BATCH_SIZE = 1000

_logger = logging.getLogger("cleanup_bucket")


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

    def list_prefix(self, prefix: str) -> Iterator[tuple[str, int]]:
        paginator = self._client.get_paginator("list_objects_v2")
        for page in paginator.paginate(Bucket=self.bucket, Prefix=prefix):
            for obj in page.get("Contents", []):
                yield str(obj["Key"]), int(obj["Size"])

    def _version_ids_for_key(self, key: str) -> list[str]:
        version_ids: list[str] = []
        paginator = self._client.get_paginator("list_object_versions")
        for page in paginator.paginate(Bucket=self.bucket, Prefix=key):
            for obj in page.get("Versions", []):
                if obj.get("Key") == key:
                    version_ids.append(str(obj["VersionId"]))
            for marker in page.get("DeleteMarkers", []):
                if marker.get("Key") == key:
                    version_ids.append(str(marker["VersionId"]))
        return version_ids

    def _raise_on_unexpected_errors(self, errors: list[dict]) -> None:
        for err in errors:
            code = err.get("Code")
            if code in ("NoSuchKey", "NotFound"):
                continue
            _logger.error(
                "failed to delete %s: %s (%s)",
                err.get("Key"),
                err.get("Message"),
                code,
            )
            raise RuntimeError("failed to delete object(s)")

    def delete_key_permanently(self, key: str) -> None:
        version_ids = self._version_ids_for_key(key)
        if version_ids:
            for i in range(0, len(version_ids), DELETE_BATCH_SIZE):
                batch = version_ids[i : i + DELETE_BATCH_SIZE]
                response = self._client.delete_objects(
                    Bucket=self.bucket,
                    Delete={"Objects": [{"Key": key, "VersionId": vid} for vid in batch]},
                )
                self._raise_on_unexpected_errors(response.get("Errors", []))
        else:
            try:
                self._client.delete_object(Bucket=self.bucket, Key=key)
            except ClientError as exc:
                code = exc.response.get("Error", {}).get("Code")
                if code not in ("NoSuchKey", "NotFound"):
                    raise

    def delete_keys(self, keys: list[str]) -> None:
        for key in keys:
            self.delete_key_permanently(key)

    def delete_key(self, key: str) -> None:
        self.delete_key_permanently(key)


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


def _tag_filter(tag: str) -> str:
    return f"ps_test_{tag}_"


def _is_safe_tag(tag: str) -> bool:
    return bool(re.fullmatch(r"[A-Za-z0-9_-]+", tag))


def _collect_keys(
    client: S3BucketClient,
    substring: str,
) -> list[str]:
    keys: list[str] = []
    for prefix in PREFIXES:
        for key, _size in client.list_prefix(prefix):
            if substring in key:
                keys.append(key)
    return keys


def _collect_all_keys_under_prefixes(client: S3BucketClient) -> list[str]:
    keys: set[str] = set()
    paginator = client._client.get_paginator("list_object_versions")
    for prefix in EMPTY_PREFIXES:
        for page in paginator.paginate(Bucket=client.bucket, Prefix=prefix):
            for obj in page.get("Versions", []):
                keys.add(str(obj["Key"]))
            for marker in page.get("DeleteMarkers", []):
                keys.add(str(marker["Key"]))
    return sorted(keys)


def main(argv: Optional[list[str]] = None) -> int:
    parser = argparse.ArgumentParser(
        description="Delete test media objects from the upload B2 bucket."
    )
    group = parser.add_mutually_exclusive_group(required=True)
    group.add_argument("--tag", help="Delete objects whose key contains ps_test_<tag>_")
    group.add_argument(
        "--all-test-media",
        action="store_true",
        help="Delete every object whose key contains ps_test_",
    )
    group.add_argument(
        "--empty-bucket",
        action="store_true",
        help="Delete every object under photos/, videos/, thumbnails/, and index/",
    )
    group.add_argument(
        "--delete-key",
        help="Delete a single object key",
    )
    parser.add_argument(
        "--bucket",
        default=os.getenv("B2_UPLOAD_BUCKET", DEFAULT_BUCKET),
        help="Upload bucket to clean (default: test0307 or $B2_UPLOAD_BUCKET)",
    )
    parser.add_argument(
        "--yes",
        action="store_true",
        help="Confirm destructive operations",
    )
    parser.add_argument("--verbose", action="store_true", help="Enable debug logging")
    args = parser.parse_args(argv)

    level = logging.DEBUG if args.verbose else logging.INFO
    logging.basicConfig(level=level, format="%(levelname)s: %(message)s")

    if args.empty_bucket:
        if not args.yes:
            _logger.error("--empty-bucket requires --yes")
            return 3
        if "test" not in args.bucket.lower() and not args.yes:
            _logger.error(
                "bucket '%s' does not look like a test bucket; pass --yes to proceed anyway",
                args.bucket,
            )
            return 3
    elif args.all_test_media:
        substring = "ps_test_"
        if not args.yes:
            _logger.error("--all-test-media requires --yes")
            return 3
    elif args.delete_key:
        substring = ""
    else:
        tag = args.tag
        if not tag:
            _logger.error("--tag must not be empty")
            return 1
        if not _is_safe_tag(tag):
            _logger.error(
                "--tag may only contain letters, numbers, underscores, and hyphens"
            )
            return 1
        substring = _tag_filter(tag)

        if "ps_test_" not in substring:
            _logger.error("refusing to delete: filter does not contain ps_test_")
            return 3

    if "test" not in args.bucket.lower() and not args.yes:
        _logger.error(
            "bucket '%s' does not look like a test bucket; pass --yes to proceed anyway",
            args.bucket,
        )
        return 3

    try:
        key_id, app_key, region, endpoint_url = _validate_credentials()
    except SystemExit as exc:
        _logger.error(str(exc))
        return 1

    client = S3BucketClient(
        bucket=args.bucket,
        region=region,
        endpoint_url=endpoint_url,
        key_id=key_id,
        app_key=app_key,
    )

    if args.delete_key:
        try:
            _logger.info("deleting s3://%s/%s", args.bucket, args.delete_key)
            client.delete_key(args.delete_key)
        except Exception as exc:  # pylint: disable=broad-except
            _logger.exception("S3 delete operation failed: %s", exc)
            return 2
        _logger.info("deleted 1 object")
        return 0

    try:
        if args.empty_bucket:
            _logger.info("scanning bucket %s under media/index prefixes", args.bucket)
            keys = _collect_all_keys_under_prefixes(client)
        else:
            _logger.info("scanning bucket %s for keys matching '%s'", args.bucket, substring)
            keys = _collect_keys(client, substring)
    except Exception as exc:  # pylint: disable=broad-except
        _logger.exception("S3 list operation failed: %s", exc)
        return 2

    if not keys:
        _logger.info("no matching objects found")
        return 0

    _logger.info("found %d matching object(s)", len(keys))
    for key in keys[:5]:
        _logger.info("  - %s", key)
    if len(keys) > 5:
        _logger.info("  ... and %d more", len(keys) - 5)

    try:
        client.delete_keys(keys)
    except Exception as exc:  # pylint: disable=broad-except
        _logger.exception("S3 delete operation failed: %s", exc)
        return 2

    _logger.info("deleted %d object(s)", len(keys))
    return 0


if __name__ == "__main__":
    sys.exit(main())
