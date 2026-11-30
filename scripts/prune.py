"""古い版を消す判断（R2 の v<日付>/ と、手元の runs/<版>/）。

R2：今の目録（manifest.json）が参照している版と、新しい [keep_latest] 個の版は残す。それ以外で [min_age_days] 日より古い版を消す。
アプリはダウンロードしたファイルを端末に持っているので、配布元の古い版は要らない。切り替わるときに古い目録を見て
落とし始めた人のため、1 つ前の版は残す。
"""
import datetime


def version_date(name):
    """'v2026-11-30' の日付。形が違えば None。"""
    name = name.rstrip("/")
    if not name.startswith("v"):
        return None
    try:
        return datetime.date.fromisoformat(name[1:])
    except ValueError:
        return None


def prunable(versions, referenced, today, keep_latest=2, min_age_days=35):
    """消してよい版（名前、古い順）。[versions] は R2 の版のフォルダーの名前、[referenced] は目録が参照している版。"""
    dated = sorted((d, v.rstrip("/")) for v in versions if (d := version_date(v)) is not None)
    keep = {v for _, v in dated[-keep_latest:]} if keep_latest > 0 else set()
    keep |= {r.rstrip("/") for r in referenced}
    return [v for d, v in dated if v not in keep and (today - d).days >= min_age_days]


def referenced_versions(manifest):
    """目録の地域のファイル（'v2026-11-30/japan.crr.gz'）が入っている版。"""
    return {r["file"].split("/", 1)[0] for r in manifest.get("regions", []) if "/" in r.get("file", "")}


def old_runs(names, keep=3):
    """手元の runs/ のうち消してよいもの（新しい [keep] 個は残す）。"""
    dated = sorted(n for n in names if version_date(n) is not None)
    return dated[:-keep] if keep > 0 else dated
