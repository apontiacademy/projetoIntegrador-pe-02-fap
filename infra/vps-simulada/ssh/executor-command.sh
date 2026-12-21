#!/bin/sh
set -eu
[ "${SSH_ORIGINAL_COMMAND:-}" = /usr/local/bin/teraploy-executor ] || exit 126
exec /usr/local/bin/teraploy-executor
