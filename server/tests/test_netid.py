from __future__ import annotations

import base64
import hashlib
import hmac

import pytest

from dcserver import netid

from .conftest import new_install_key

PEPPER = b"p" * 32


@pytest.mark.parametrize(
    ("ip", "network"),
    [
        ("203.0.113.5", "203.0.113.0/24"),
        ("203.0.113.255", "203.0.113.0/24"),
        ("203.0.114.0", "203.0.114.0/24"),
        ("0.0.0.0", "0.0.0.0/24"),
        ("255.255.255.255", "255.255.255.0/24"),
        ("  203.0.113.5 \n", "203.0.113.0/24"),
        ("2001:db8:1234:5678::1", "2001:db8:1234::/48"),
        ("2001:db8:1234:ffff:ffff:ffff:ffff:ffff", "2001:db8:1234::/48"),
        ("2001:DB8:1235::", "2001:db8:1235::/48"),
        ("::1", "::/48"),
        # An IPv4 client seen through an IPv6 socket counts as its IPv4 network, not as all of ::/48.
        ("::ffff:203.0.113.5", "203.0.113.0/24"),
        ("::ffff:cb00:7105", "203.0.113.0/24"),
    ],
)
def test_the_network_of_an_address(ip, network):
    assert netid.network_of(ip) == network


@pytest.mark.parametrize(
    "ip",
    ["", "   ", "localhost", "203.0.113", "203.0.113.256", "203.0.113.05", "203.0.113.5:443", "203.0.113.0/24",
     "[2001:db8::1]", "2001:db8::g"],
)
def test_what_is_not_an_address_is_one_unknown_network(ip):
    assert netid.network_of(ip) == "unknown"


def test_the_network_hash_is_peppered_and_the_same_within_a_network():
    expected = hmac.new(PEPPER, b"net:203.0.113.0/24", hashlib.sha256).hexdigest()
    assert netid.hash_network(PEPPER, "203.0.113.5") == netid.hash_network(PEPPER, "203.0.113.99") == expected
    assert netid.hash_network(PEPPER, "203.0.114.5") != expected
    assert netid.hash_network(b"q" * 32, "203.0.113.5") != expected
    assert netid.hash_network(PEPPER, "2001:db8:1::1") == netid.hash_network(PEPPER, "2001:db8:1:ffff::2")


def test_a_well_formed_installation_key_is_hashed():
    key = new_install_key()
    assert len(base64.urlsafe_b64decode(key + "=")) == 32
    expected = hmac.new(PEPPER, f"install:{key}".encode(), hashlib.sha256).hexdigest()
    assert netid.hash_install_key(PEPPER, key) == expected
    # The same value as a network and as a key never hashes alike.
    assert netid.hash_install_key(PEPPER, key) != netid.hash_network(PEPPER, key)


@pytest.mark.parametrize("key", [None, "", "a" * 42, "a" * 44, "a" * 42 + "+", "a" * 42 + "/", "a" * 42 + "=", "é" * 43,
                                 " " + "a" * 42])
def test_anything_else_is_no_key(key):
    assert netid.hash_install_key(PEPPER, key) is None
