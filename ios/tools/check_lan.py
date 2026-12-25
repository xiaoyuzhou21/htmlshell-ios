#!/usr/bin/env python3
"""v3.6 experimental LAN multiplayer static checks (no iOS SDK needed).

Verifies the protocol-v1 contract shared with Android stays wired:
Bonjour type/TXT/instance name, hello/welcome/reject/msg/peers/
ping/pong/bye packets, 256KB line cap, pairing-code gate, the
window.StarDockLAN JS bridge + stardock-lan event, and the
settings entry. Run from the source root:
    python3 tools/check_lan.py
"""
import plistlib
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
failures = []


def check(cond, msg):
    print(('OK   ' if cond else 'FAIL ') + msg)
    if not cond:
        failures.append(msg)


lan = (ROOT / 'HSLAN.m').read_text(encoding='utf-8')
main = (ROOT / 'main.m').read_text(encoding='utf-8')
info = plistlib.load(open(ROOT / 'Info.plist', 'rb'))

check(info['CFBundleShortVersionString'] == '3.6.1'
      and info['CFBundleVersion'] == '361', 'version 3.6.1 (361)')
check(info['CFBundleIdentifier'] == 'com.mystar.htmlshell',
      'Bundle ID unchanged (in-place upgrade keeps data)')
check('_stardock._tcp' in info.get('NSBonjourServices', []),
      'NSBonjourServices includes _stardock._tcp')
check('局域网联机' in info.get('NSLocalNetworkUsageDescription', ''),
      'local-network usage text mentions LAN multiplayer')

for needle, msg in [
    ('_stardock._tcp.', 'Bonjour type _stardock._tcp.'),
    ('StarDock-%@', 'instance name StarDock-<shortid>'),
    ('@"v": [@"1"', 'TXT v=1'),
    ('@"room":', 'TXT room'),
    ('@"host":', 'TXT host'),
    ('256 * 1024', '256KB per-line cap'),
    ('arc4random_uniform(10000)', '4-digit pairing code'),
    ('@"hello"', 'hello packet'),
    ('@"welcome"', 'welcome packet'),
    ('@"reject"', 'reject packet'),
    ('bad_code', 'reject reason bad_code'),
    ('@"peers"', 'peers packet'),
    ('@"ping"', 'ping packet'),
    ('@"pong"', 'pong packet'),
    ('@"bye"', 'bye packet'),
    ('@"from"', 'relay stamps from'),
    ('searchForServicesOfType', 'Bonjour browsing'),
    ('resolveWithTimeout', 'service resolve before join'),
    ('HSLANStateChangedNotification', 'state change notification'),
]:
    check(needle in lan, f'HSLAN.m: {msg}')

for needle, msg in [
    ('window.StarDockLAN', 'JS bridge object injected'),
    ('available:true', 'StarDockLAN.available'),
    ('onMessage:function', 'StarDockLAN.onMessage'),
    ('peers:function', 'StarDockLAN.peers()'),
    ('state:function', 'StarDockLAN.state()'),
    ('broadcast:function', 'StarDockLAN.broadcast()'),
    ("CustomEvent('stardock-lan'", 'stardock-lan CustomEvent'),
    ("action:'lanSend'", 'lanSend via shellBridge'),
    ('"lanSend"', 'native lanSend handler'),
    ('"lanStateRequest"', 'native lanStateRequest handler'),
    ('presentLAN', 'LAN panel presentation'),
    ('lanPill', 'native LAN status pill'),
    ('HSLANViewController', 'settings entry pushes LAN panel'),
]:
    check(needle in main, f'main.m: {msg}')

print('\nALL LAN CHECKS OK' if not failures
      else f'\n{len(failures)} FAILURE(S)')
sys.exit(1 if failures else 0)
