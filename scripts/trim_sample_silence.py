"""Trims leading and trailing silence from instrument sample .ogg files.

The audio is stream-copied rather than re-encoded, so the samples that survive are bit-exact.
Ogg can only be cut on a page boundary, so a few milliseconds more than asked for may remain;
the cut always errs towards keeping audio. Only silence touching an edge is removed, gaps inside
a decaying tail are kept, and samples that are already tight are left untouched.
"""

import argparse
import json
import re
import subprocess
import sys
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parent.parent

SILENCE_START_RE = re.compile(r"silence_start: (-?[\d.]+)")
SILENCE_END_RE = re.compile(r"silence_end: (-?[\d.]+)")

# How close to an edge a silence block must sit to count as leading or trailing silence.
EDGE_TOLERANCE = 0.005
# Ogg page granularity, plus room for the padding the cut keeps on each side.
LENGTH_SLACK = 0.25


def run(command):
    result = subprocess.run(command, capture_output=True, text=True, encoding="utf-8", errors="replace")
    return result.returncode, (result.stdout or "") + (result.stderr or "")


def duration_of(path):
    code, output = run([
        "ffprobe", "-v", "error", "-select_streams", "a:0",
        "-show_entries", "format=duration", "-of", "json", str(path),
    ])
    if code != 0:
        raise SystemExit("ffprobe failed on %s:\n%s" % (path, output))
    return float(json.loads(output)["format"]["duration"])


def silence_blocks(path, threshold, min_silence):
    code, output = run([
        "ffmpeg", "-v", "info", "-i", str(path),
        "-af", "silencedetect=noise=%s:d=%s" % (threshold, min_silence),
        "-f", "null", "-",
    ])
    if code != 0:
        raise SystemExit("silence detection failed on %s:\n%s" % (path, output))
    starts = [float(value) for value in SILENCE_START_RE.findall(output)]
    ends = [float(value) for value in SILENCE_END_RE.findall(output)]
    return [(start, ends[i] if i < len(ends) else None) for i, start in enumerate(starts)]


def content_bounds(blocks, duration):
    """Returns the first and last instant that carries audible signal."""
    start = 0.0
    end = duration
    for block_start, block_end in blocks:
        if block_start <= EDGE_TOLERANCE and block_end is not None:
            start = max(start, block_end)
        if block_end is None or block_end >= duration - EDGE_TOLERANCE:
            end = min(end, block_start)
    return start, end


def cut(source, destination, start, end):
    command = ["ffmpeg", "-v", "error", "-y", "-i", str(source)]
    if start > 0:
        command += ["-ss", "%.6f" % start]
    code, output = run(command + ["-to", "%.6f" % end, "-c", "copy", str(destination)])
    if code != 0:
        raise SystemExit("cutting failed for %s:\n%s" % (source, output))


def trim(path, args):
    duration = duration_of(path)
    content_start, content_end = content_bounds(silence_blocks(path, args.threshold, args.min_silence), duration)
    if content_end <= content_start:
        return "silent", None

    start = max(0.0, content_start - args.pad)
    end = min(duration, content_end + args.pad)
    if start + (duration - end) < args.min_trim:
        return "tight", None

    old_size = path.stat().st_size
    if args.dry_run:
        return "trim", (duration, end - start, old_size, None)

    temporary = path.with_suffix(".trim.ogg")
    cut(path, temporary, start, end)
    trimmed = duration_of(temporary)
    if not end - start <= trimmed <= end - start + LENGTH_SLACK:
        temporary.unlink()
        raise SystemExit("%s: expected about %.3fs after cutting but got %.3fs" % (path, end - start, trimmed))

    new_size = temporary.stat().st_size
    temporary.replace(path)
    return "trim", (duration, trimmed, old_size, new_size)


def collect(paths):
    files = []
    for raw in paths:
        path = Path(raw)
        if not path.is_absolute():
            path = REPO_ROOT / path
        if path.is_dir():
            files.extend(sorted(path.rglob("*.ogg")))
        elif path.suffix == ".ogg":
            files.append(path)
        else:
            raise SystemExit("not an .ogg file or directory: %s" % path)
    return files


def parse_args():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("paths", nargs="*", help=".ogg files or directories to trim")
    parser.add_argument("--paths-from", type=Path, help="file holding one path per line")
    parser.add_argument("--threshold", default="-60dB", help="silence level, as an ffmpeg volume (default: -60dB)")
    parser.add_argument("--min-silence", type=float, default=0.02, help="shortest silence to detect, in seconds")
    parser.add_argument("--pad", type=float, default=0.02, help="seconds of silence to keep on each side")
    parser.add_argument("--min-trim", type=float, default=0.05, help="leave a sample alone below this total saving")
    parser.add_argument("--dry-run", action="store_true", help="report what would change without rewriting anything")
    args = parser.parse_args()

    if args.paths_from:
        args.paths += [line.strip() for line in args.paths_from.read_text(encoding="utf-8").splitlines() if
                       line.strip()]
    if not args.paths:
        parser.error("no paths given")
    return args


def main():
    args = parse_args()
    counts = {"trim": 0, "tight": 0, "silent": 0}
    seconds_before = seconds_after = bytes_before = bytes_after = 0

    for path in collect(args.paths):
        outcome, measurements = trim(path, args)
        counts[outcome] += 1
        if outcome == "silent":
            print("%-40s silent at %s, skipped" % (path.name, args.threshold), file=sys.stderr)
        elif measurements:
            old_duration, new_duration, old_size, new_size = measurements
            seconds_before += old_duration
            seconds_after += new_duration
            bytes_before += old_size
            bytes_after += new_size if new_size else old_size
            print("%-40s %6.2fs -> %5.2fs  %7d -> %s" % (
                path.name, old_duration, new_duration, old_size,
                "%6d bytes" % new_size if new_size else "?"))

    print("\n%d trimmed, %d already tight, %d silent" % (counts["trim"], counts["tight"], counts["silent"]))
    if counts["trim"]:
        print("%.1fs -> %.1fs of audio" % (seconds_before, seconds_after))
        if not args.dry_run:
            print("%.2f MB -> %.2f MB" % (bytes_before / 1048576, bytes_after / 1048576))
    if args.dry_run:
        print("(dry run, nothing written)")


if __name__ == "__main__":
    main()
