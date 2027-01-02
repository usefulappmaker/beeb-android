#!/bin/sh
# SPDX-License-Identifier: GPL-3.0-or-later
set -eu
cd "$(dirname "$0")/.."
exec python3 -I scripts/setup_development_signing.py "$@"
