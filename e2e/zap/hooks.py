"""Hooks of zap-baseline.py (--hook), run inside the ZAP container by scripts/zap-stack-checks.sh.

zap-baseline.py starts its spider at the root of the site, whatever path the target has. Ahem denies the
root to everyone, so the spider would never read a page.
"""

import os


def zap_spider(zap, target):
    return zap, os.environ["AHEM_ZAP_SPIDER_URL"]


def zap_pre_shutdown(zap):
    with open("/zap/wrk/urls.txt", "w", encoding="utf-8") as out:
        out.write("".join(url + "\n" for url in sorted(zap.core.urls())))
