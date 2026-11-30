"""Just enough of Mapbox Vector Tiles (spec 2.1) for the extras set: read the point features of a tile
(properties and positions) and write tiles of point layers.

https://github.com/mapbox/vector-tile-spec/tree/master/2.1
"""
from __future__ import annotations

import struct
from collections.abc import Iterator
from dataclasses import dataclass, field
from typing import Any

POINT = 1
EXTENT = 4096


def _varint(buf: bytes, pos: int) -> tuple[int, int]:
    result = shift = 0
    while True:
        byte = buf[pos]
        pos += 1
        result |= (byte & 0x7F) << shift
        shift += 7
        if not byte & 0x80:
            return result, pos


def _fields(buf: bytes) -> Iterator[tuple[int, int, Any]]:
    pos = 0
    while pos < len(buf):
        key, pos = _varint(buf, pos)
        number, wire = key >> 3, key & 7
        if wire == 0:
            value, pos = _varint(buf, pos)
        elif wire == 2:
            length, pos = _varint(buf, pos)
            value = buf[pos: pos + length]
            pos += length
        elif wire == 1:
            value = buf[pos: pos + 8]
            pos += 8
        elif wire == 5:
            value = buf[pos: pos + 4]
            pos += 4
        else:
            raise ValueError(f"unsupported wire type {wire}")
        yield number, wire, value


def _packed(buf: bytes) -> list[int]:
    values = []
    pos = 0
    while pos < len(buf):
        value, pos = _varint(buf, pos)
        values.append(value)
    return values


def _unzigzag(value: int) -> int:
    return (value >> 1) ^ -(value & 1)


def _value(buf: bytes) -> Any:
    for number, _wire, value in _fields(buf):
        if number == 1:
            return value.decode("utf-8")
        if number == 2:
            return struct.unpack("<f", value)[0]
        if number == 3:
            return struct.unpack("<d", value)[0]
        if number in (4, 5):
            return value
        if number == 6:
            return _unzigzag(value)
        if number == 7:
            return bool(value)
    return None


@dataclass
class Point:
    x: int
    y: int
    properties: dict[str, Any]


@dataclass
class Layer:
    name: str
    extent: int = EXTENT
    points: list[Point] = field(default_factory=list)


def read_points(data: bytes, layer_names: set[str]) -> dict[str, Layer]:
    """The point features of the named layers (other geometries are skipped)."""
    layers: dict[str, Layer] = {}
    for number, _wire, raw_layer in _fields(data):
        if number != 3:
            continue
        name = None
        extent = EXTENT
        keys: list[str] = []
        values: list[Any] = []
        features: list[bytes] = []
        for lnum, _lw, lval in _fields(raw_layer):
            if lnum == 1:
                name = lval.decode("utf-8")
            elif lnum == 2:
                features.append(lval)
            elif lnum == 3:
                keys.append(lval.decode("utf-8"))
            elif lnum == 4:
                values.append(_value(lval))
            elif lnum == 5:
                extent = lval
        if name not in layer_names:
            continue
        layer = layers.setdefault(name, Layer(name, extent))
        for raw in features:
            tags: list[int] = []
            geometry: list[int] = []
            geom_type = 0
            for fnum, _fw, fval in _fields(raw):
                if fnum == 2:
                    tags = _packed(fval)
                elif fnum == 3:
                    geom_type = fval
                elif fnum == 4:
                    geometry = _packed(fval)
            if geom_type != POINT or not geometry:
                continue
            properties = {keys[tags[i]]: values[tags[i + 1]] for i in range(0, len(tags) - 1, 2)}
            x = y = 0
            pos = 0
            while pos < len(geometry):
                command = geometry[pos]
                count = command >> 3
                pos += 1
                if command & 7 != 1:  # MoveTo only, in a point geometry
                    break
                for _ in range(count):
                    x += _unzigzag(geometry[pos])
                    y += _unzigzag(geometry[pos + 1])
                    pos += 2
                    layer.points.append(Point(x, y, properties))
    return layers


def _write_varint(out: bytearray, value: int) -> None:
    while True:
        byte = value & 0x7F
        value >>= 7
        if value:
            out.append(byte | 0x80)
        else:
            out.append(byte)
            return


def _key(out: bytearray, number: int, wire: int) -> None:
    _write_varint(out, (number << 3) | wire)


def _bytes_field(out: bytearray, number: int, data: bytes) -> None:
    _key(out, number, 2)
    _write_varint(out, len(data))
    out += data


def _zigzag(value: int) -> int:
    return (value << 1) ^ (value >> 63)


def _encode_value(value: Any) -> bytes:
    out = bytearray()
    if isinstance(value, bool):
        _key(out, 7, 0)
        _write_varint(out, int(value))
    elif isinstance(value, int):
        _key(out, 6, 0)
        _write_varint(out, _zigzag(value))
    elif isinstance(value, float):
        _key(out, 3, 1)
        out += struct.pack("<d", value)
    else:
        _bytes_field(out, 1, str(value).encode("utf-8"))
    return bytes(out)


def write_tile(layers: list[Layer]) -> bytes:
    """A tile of point layers (one MoveTo per feature)."""
    tile = bytearray()
    for layer in layers:
        if not layer.points:
            continue
        keys: dict[str, int] = {}
        values: dict[tuple[type, Any], int] = {}
        encoded_values: list[bytes] = []
        body = bytearray()
        _key(body, 15, 0)
        _write_varint(body, 2)
        _bytes_field(body, 1, layer.name.encode("utf-8"))
        for point in layer.points:
            tags: list[int] = []
            for k, v in point.properties.items():
                if v is None:
                    continue
                if k not in keys:
                    keys[k] = len(keys)
                vk = (type(v), v)
                if vk not in values:
                    values[vk] = len(values)
                    encoded_values.append(_encode_value(v))
                tags += [keys[k], values[vk]]
            feature = bytearray()
            packed = bytearray()
            for t in tags:
                _write_varint(packed, t)
            _bytes_field(feature, 2, bytes(packed))
            _key(feature, 3, 0)
            _write_varint(feature, POINT)
            geometry = bytearray()
            for g in (1 | (1 << 3), _zigzag(point.x), _zigzag(point.y)):
                _write_varint(geometry, g)
            _bytes_field(feature, 4, bytes(geometry))
            _bytes_field(body, 2, bytes(feature))
        for k in keys:
            _bytes_field(body, 3, k.encode("utf-8"))
        for v in encoded_values:
            _bytes_field(body, 4, v)
        _key(body, 5, 0)
        _write_varint(body, layer.extent)
        _bytes_field(tile, 3, bytes(body))
    return bytes(tile)
