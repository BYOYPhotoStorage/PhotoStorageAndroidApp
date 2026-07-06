#!/usr/bin/env python3
"""Verify that media injected by the companion app uploaded to the test B2 bucket."""

from __future__ import annotations

import argparse
import hashlib
import json
import logging
import os
import sys
from dataclasses import dataclass
from datetime import datetime, timezone
from pathlib import Path
from typing import Iterable, Iterator, Optional

import boto3
from botocore.config import Config
from dotenv import load_dotenv

load_dotenv()

DEFAULT_BUCKET = "test0307"
DEFAULT_REGION = "us-west-004"
DEFAULT_REPORT_DIR = "./e2e-reports"
DEFAULT_ENDPOINT_TEMPLATE = "https://s3.{region}.backblazeb2.com"
PREFIXES = ["photos/", "videos/", "thumbnails/"]
CHUNK_SIZE = 1024 * 1024  # 1 MiB

_logger = logging.getLogger("verify_bucket")


def _parse_bool(value: str) -> bool:
    lowered = value.lower()
    if lowered in ("true", "1", "yes"):
        return True
    if lowered in ("false", "0", "no"):
        return False
    raise argparse.ArgumentTypeError(f"expected boolean, got {value!r}")


@dataclass(frozen=True)
class ReportItem:
    sequence: int
    source_bucket: str
    source_key: str
    source_sha256: str
    display_name: str
    mime_type: str
    size_bytes: int
    sha256: str
    media_store_uri: str
    kind: str

    @classmethod
    def from_dict(cls, data: dict) -> "ReportItem":
        return cls(
            sequence=int(data["sequence"]),
            source_bucket=str(data.get("sourceBucket", "")),
            source_key=str(data.get("sourceKey", "")),
            source_sha256=str(data.get("sourceSha256", "")),
            display_name=str(data["displayName"]),
            mime_type=str(data.get("mimeType", "")),
            size_bytes=int(data["sizeBytes"]),
            sha256=str(data["sha256"]),
            media_store_uri=str(data.get("mediaStoreUri", "")),
            kind=str(data["kind"]),
        )

    @classmethod
    def thumbnail_for(cls, photo_item: "ReportItem") -> "ReportItem":
        """Return a placeholder report item for the main-app-generated thumbnail."""
        basename = photo_item.display_name.rsplit(".", 1)[0]
        return cls(
            sequence=photo_item.sequence,
            source_bucket="",
            source_key="",
            source_sha256="",
            display_name=f"{basename}.webp",
            mime_type="image/webp",
            size_bytes=0,
            sha256="",
            media_store_uri="",
            kind="thumbnail",
        )


@dataclass
class BucketObject:
    key: str
    size: int
    etag: str
    sha256: Optional[str] = None


@dataclass
class MatchResult:
    found: bool
    match_type: str
    bucket_key: Optional[str] = None
    bucket_size: Optional[int] = None
    bucket_etag: Optional[str] = None
    bucket_sha256: Optional[str] = None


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
        self._sha256_cache: dict[str, str] = {}
        self._client = boto3.client(
            "s3",
            region_name=region,
            endpoint_url=endpoint_url,
            aws_access_key_id=key_id,
            aws_secret_access_key=app_key,
            config=Config(signature_version="s3v4"),
        )

    def list_prefix(self, prefix: str) -> Iterator[BucketObject]:
        paginator = self._client.get_paginator("list_objects_v2")
        for page in paginator.paginate(Bucket=self.bucket, Prefix=prefix):
            for obj in page.get("Contents", []):
                yield BucketObject(
                    key=str(obj["Key"]),
                    size=int(obj["Size"]),
                    etag=str(obj["ETag"]),
                )

    def sha256_of(self, key: str) -> str:
        if key in self._sha256_cache:
            return self._sha256_cache[key]
        hasher = hashlib.sha256()
        response = self._client.get_object(Bucket=self.bucket, Key=key)
        body = response["Body"]
        try:
            if hasattr(body, "iter_chunks"):
                for chunk in body.iter_chunks(CHUNK_SIZE):
                    hasher.update(chunk)
            else:
                while True:
                    chunk = body.read(CHUNK_SIZE)
                    if not chunk:
                        break
                    hasher.update(chunk)
        finally:
            body.close()
        digest = hasher.hexdigest()
        self._sha256_cache[key] = digest
        return digest


class BucketVerifier:
    def __init__(
        self,
        client: S3BucketClient,
        tag: str,
        report_path: Path,
        require_exact: bool,
        verify_thumbnails: bool,
    ) -> None:
        self.client = client
        self.tag = tag
        self.report_path = report_path
        self.require_exact = require_exact
        self.verify_thumbnails = verify_thumbnails
        self.expected_items: list[ReportItem] = []
        self.bucket_objects: list[BucketObject] = []

    def load_report(self) -> list[ReportItem]:
        try:
            data = json.loads(self.report_path.read_text(encoding="utf-8"))
        except (OSError, json.JSONDecodeError) as exc:
            raise SystemExit(f"cannot read report {self.report_path}: {exc}") from exc

        report_tag = data.get("tag")
        if report_tag != self.tag:
            raise SystemExit(
                f"report tag '{report_tag}' does not match CLI tag '{self.tag}'"
            )

        items = [ReportItem.from_dict(item) for item in data.get("items", [])]
        if self.verify_thumbnails:
            thumbnail_items = [
                ReportItem.thumbnail_for(item)
                for item in items
                if item.kind.lower() == "photo"
            ]
            items = items + thumbnail_items

        if not items:
            _logger.warning("report contains no items")
        self.expected_items = items
        return items

    def gather_objects(self) -> list[BucketObject]:
        objects: list[BucketObject] = []
        for prefix in PREFIXES:
            prefix_objects = list(self.client.list_prefix(prefix))
            _logger.debug("listed %d objects under %s", len(prefix_objects), prefix)
            objects.extend(prefix_objects)
        self.bucket_objects = objects
        return objects

    @staticmethod
    def _basename(display_name: str) -> str:
        if "." in display_name:
            return display_name.rsplit(".", 1)[0]
        return display_name

    def _search_token_and_prefixes(self, item: ReportItem) -> tuple[str, list[str]]:
        kind = item.kind.lower()
        if kind == "video":
            return self._basename(item.display_name), ["videos/"]
        if kind == "thumbnail":
            return item.display_name, ["thumbnails/"]
        return item.display_name, ["photos/"]

    def _find_candidates(
        self,
        item: ReportItem,
        objects: Iterable[BucketObject],
        consumed: set[str],
    ) -> list[BucketObject]:
        token, allowed_prefixes = self._search_token_and_prefixes(item)
        candidates = []
        for obj in objects:
            if obj.key in consumed:
                continue
            if not any(obj.key.startswith(prefix) for prefix in allowed_prefixes):
                continue
            if token in obj.key:
                candidates.append(obj)
        return candidates

    def _match_item(
        self,
        item: ReportItem,
        objects: Iterable[BucketObject],
        consumed: set[str],
    ) -> MatchResult:
        candidates = self._find_candidates(item, objects, consumed)
        if not candidates:
            return MatchResult(found=False, match_type="missing")

        if item.kind.lower() == "thumbnail":
            first = candidates[0]
            consumed.add(first.key)
            return MatchResult(
                found=True,
                match_type="presence",
                bucket_key=first.key,
                bucket_size=first.size,
                bucket_etag=first.etag,
            )

        for candidate in candidates:
            if candidate.size != item.size_bytes:
                continue
            digest = self.client.sha256_of(candidate.key)
            candidate.sha256 = digest
            if digest == item.sha256:
                consumed.add(candidate.key)
                return MatchResult(
                    found=True,
                    match_type="exact",
                    bucket_key=candidate.key,
                    bucket_size=candidate.size,
                    bucket_etag=candidate.etag,
                    bucket_sha256=digest,
                )

        if self.require_exact:
            sized = next((c for c in candidates if c.size == item.size_bytes), None)
            chosen = sized if sized is not None else candidates[0]
            if chosen.size != item.size_bytes:
                match_type = "sizeMismatch"
            else:
                chosen.sha256 = chosen.sha256 or self.client.sha256_of(chosen.key)
                match_type = "hashMismatch"
            consumed.add(chosen.key)
            return MatchResult(
                found=False,
                match_type=match_type,
                bucket_key=chosen.key,
                bucket_size=chosen.size,
                bucket_etag=chosen.etag,
                bucket_sha256=chosen.sha256,
            )

        first = candidates[0]
        consumed.add(first.key)
        return MatchResult(
            found=True,
            match_type="presence",
            bucket_key=first.key,
            bucket_size=first.size,
            bucket_etag=first.etag,
            bucket_sha256=first.sha256,
        )

    def match_all(self) -> tuple[list[tuple[ReportItem, MatchResult]], list[BucketObject]]:
        consumed: set[str] = set()
        results: list[tuple[ReportItem, MatchResult]] = []
        for item in self.expected_items:
            result = self._match_item(item, self.bucket_objects, consumed)
            results.append((item, result))

        unexpected = self._find_unexpected(consumed)
        return results, unexpected

    def _find_unexpected(self, consumed: set[str]) -> list[BucketObject]:
        unexpected: list[BucketObject] = []
        marker = f"ps_test_{self.tag}"
        for obj in self.bucket_objects:
            if obj.key in consumed:
                continue
            if not self.verify_thumbnails and obj.key.startswith("thumbnails/"):
                continue
            if marker in obj.key:
                unexpected.append(obj)
        return unexpected

    def write_report(
        self,
        results: list[tuple[ReportItem, MatchResult]],
        unexpected: list[BucketObject],
        output_dir: Path,
    ) -> Path:
        output_dir.mkdir(parents=True, exist_ok=True)

        found_items: list[dict] = []
        missing: list[dict] = []
        mismatched: list[dict] = []

        for item, match in results:
            base = {
                "displayName": item.display_name,
                "kind": item.kind,
                "expectedSha256": item.sha256,
                "expectedSizeBytes": item.size_bytes,
            }
            if match.match_type == "missing":
                missing.append({**base, "found": False, "matchType": "missing"})
            elif match.match_type in ("sizeMismatch", "hashMismatch"):
                mismatched.append(
                    {
                        **base,
                        "found": False,
                        "matchType": match.match_type,
                        "bucketKey": match.bucket_key,
                        "bucketSize": match.bucket_size,
                        "bucketETag": match.bucket_etag,
                    }
                )
            else:
                found_items.append(
                    {
                        **base,
                        "found": True,
                        "matchType": match.match_type,
                        "bucketKey": match.bucket_key,
                        "bucketSize": match.bucket_size,
                        "bucketETag": match.bucket_etag,
                    }
                )

        report = {
            "tag": self.tag,
            "bucket": self.client.bucket,
            "verifiedAt": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
            "allFound": (
                all(match.found for _, match in results) and len(unexpected) == 0
            ),
            "unexpectedCount": len(unexpected),
            "requireExact": self.require_exact,
            "items": found_items,
            "missing": missing,
            "mismatched": mismatched,
            "unexpected": [
                {
                    "bucketKey": obj.key,
                    "bucketSize": obj.size,
                    "bucketETag": obj.etag,
                }
                for obj in unexpected
            ],
        }

        out_path = output_dir / f"verified-{self.tag}.json"
        out_path.write_text(json.dumps(report, indent=2), encoding="utf-8")
        return out_path

    def run(self, output_dir: Path) -> bool:
        self.load_report()
        _logger.info("loaded report with %d expected item(s)", len(self.expected_items))

        self.gather_objects()
        _logger.info(
            "listed %d object(s) in bucket %s", len(self.bucket_objects), self.client.bucket
        )

        results, unexpected = self.match_all()

        exact = sum(1 for _, m in results if m.match_type == "exact")
        presence = sum(1 for _, m in results if m.match_type == "presence")
        missing = sum(1 for _, m in results if m.match_type == "missing")
        mismatched = sum(
            1 for _, m in results if m.match_type in ("sizeMismatch", "hashMismatch")
        )
        _logger.info(
            "exact=%d presence=%d missing=%d mismatched=%d unexpected=%d",
            exact,
            presence,
            missing,
            mismatched,
            len(unexpected),
        )

        out_path = self.write_report(results, unexpected, output_dir)
        _logger.info("wrote verification report to %s", out_path)

        success = all(m.found for _, m in results) and len(unexpected) == 0
        return success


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


def main(argv: Optional[list[str]] = None) -> int:
    parser = argparse.ArgumentParser(
        description="Verify uploaded test media in a Backblaze B2 bucket."
    )
    parser.add_argument(
        "--tag", required=True, help="Run identifier shared with the companion app"
    )
    parser.add_argument(
        "--report",
        type=Path,
        help="Path to the companion app's injection report JSON",
    )
    parser.add_argument(
        "--bucket",
        default=os.getenv("B2_UPLOAD_BUCKET", DEFAULT_BUCKET),
        help="Upload bucket to inspect (default: test0307 or $B2_UPLOAD_BUCKET)",
    )
    parser.add_argument(
        "--output",
        default=os.getenv("E2E_REPORT_DIR", DEFAULT_REPORT_DIR),
        type=Path,
        help=(
            "Directory for the verification report "
            "(default: ./e2e-reports or $E2E_REPORT_DIR)"
        ),
    )
    parser.add_argument(
        "--require-exact",
        action="store_true",
        help="Treat presence-only matches as failures",
    )
    parser.add_argument(
        "--verify-thumbnails",
        action="store_true",
        help="Also verify generated thumbnails (default: ignore thumbnails)",
    )
    parser.add_argument(
        "--expect-found",
        type=_parse_bool,
        default=True,
        help="When false, expect zero objects matching the tag (default: true)",
    )
    parser.add_argument("--verbose", action="store_true", help="Enable debug logging")
    args = parser.parse_args(argv)

    level = logging.DEBUG if args.verbose else logging.INFO
    logging.basicConfig(level=level, format="%(levelname)s: %(message)s")

    report_path = args.report
    if report_path is None:
        report_path = Path(DEFAULT_REPORT_DIR) / f"{args.tag}.json"

    if args.expect_found and not report_path.is_file():
        _logger.error("report file not found: %s", report_path)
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

    if not args.expect_found:
        marker = f"ps_test_{args.tag}"
        found = []
        for prefix in PREFIXES:
            for obj in client.list_prefix(prefix):
                if marker in obj.key:
                    found.append(obj.key)
        if found:
            _logger.error("expected no objects for tag %s, found %d", args.tag, len(found))
            for key in found[:5]:
                _logger.error("  - %s", key)
            return 1
        _logger.info("no objects found for tag %s", args.tag)
        return 0

    verifier = BucketVerifier(
        client=client,
        tag=args.tag,
        report_path=report_path,
        require_exact=args.require_exact,
        verify_thumbnails=args.verify_thumbnails,
    )

    try:
        success = verifier.run(args.output)
    except SystemExit as exc:
        _logger.error(str(exc))
        return 2
    except Exception as exc:  # pylint: disable=broad-except
        _logger.exception("S3 operation failed: %s", exc)
        return 3

    if not success:
        _logger.error("verification failed")
        return 1

    _logger.info("verification passed")
    return 0


if __name__ == "__main__":
    sys.exit(main())
