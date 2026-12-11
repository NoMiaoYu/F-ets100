#!/usr/bin/env python3
"""Start the local JSON API used by the native desktop UI."""

from __future__ import annotations

import sys

from fastets.ui.local_api import main

if __name__ == "__main__":
    sys.exit(main())
