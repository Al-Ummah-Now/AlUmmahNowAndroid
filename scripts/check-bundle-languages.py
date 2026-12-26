#!/usr/bin/env python3
"""Fails when Play would split an app bundle by language.

    python3 scripts/check-bundle-languages.py app.aab [more.aab ...]
    python3 scripts/check-bundle-languages.py --self-test

With such a split Play installs only the device's languages. The in-app language switch then has no texts to show for the
other one until Play has fetched them, while the layout and the digits already changed. Splitting is the default, so the
bundle has to turn it off: BundleConfig.pb, optimizations (2) > splits_config (1) > split_dimension (1), with
value (1) = LANGUAGE (3) and negate (2) = true.
"""
import sys
import zipfile

LANGUAGE = 3


def varint(data, at):
    value = shift = 0
    while True:
        byte = data[at]
        value |= (byte & 0x7F) << shift
        at, shift = at + 1, shift + 7
        if byte < 0x80:
            return value, at


def fields(data):
    """(number, value) of each protobuf field: an int for a varint, bytes for a message or string."""
    at = 0
    while at < len(data):
        key, at = varint(data, at)
        number, kind = key >> 3, key & 7
        if kind == 0:
            value, at = varint(data, at)
        elif kind == 2:
            size, at = varint(data, at)
            value, at = data[at:at + size], at + size
        else:
            size = {1: 8, 5: 4}[kind]
            value, at = data[at:at + size], at + size
        yield number, value


def inside(messages, number):
    return [value for message in messages for n, value in fields(message) if n == number]


def keeps_languages_together(config):
    dimensions = inside(inside(inside([config], 2), 1), 1)
    return any(dict(fields(d)).get(1) == LANGUAGE and dict(fields(d)).get(2) == 1 for d in dimensions)


def self_test():
    def message(number, body):
        return bytes([number << 3 | 2, len(body)]) + body

    def config(*dimensions):
        return message(1, b"\x12\x011") + message(2, message(1, b"".join(message(1, d) for d in dimensions)))

    abi, off, on = b"\x08\x01", b"\x08\x03\x10\x01", b"\x08\x03"
    assert keeps_languages_together(config(abi, off))
    assert not keeps_languages_together(config(abi, on))
    assert not keeps_languages_together(config(b"\x08\x01\x10\x01"))
    assert not keeps_languages_together(config())
    assert not keeps_languages_together(b"")
    print("ok")


def main(paths):
    if paths == ["--self-test"]:
        return self_test()
    if not paths:
        sys.exit("no bundle to check")
    split = []
    for path in paths:
        with zipfile.ZipFile(path) as bundle:
            together = keeps_languages_together(bundle.read("BundleConfig.pb"))
        print(f"{path}: {'both languages in every install' if together else 'SPLIT BY LANGUAGE'}")
        if not together:
            split.append(path)
    if split:
        sys.exit("set bundle.language.enableSplit = false (build-logic, AndroidApplicationConventionPlugin)")


main(sys.argv[1:])
