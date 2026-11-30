import datetime
import unittest

import prune


class PruneTest(unittest.TestCase):
    today = datetime.date(2027, 3, 3)

    def test_keeps_referenced_and_latest_and_recent(self):
        versions = ["v2026-11-30/", "v2026-12-03/", "v2027-01-03/", "v2027-02-03/", "v2027-03-03/", "other/"]
        # 2026-12-03 の版は、失敗した地域のため目録がまだ参照している
        referenced = {"v2026-12-03", "v2027-03-03"}
        self.assertEqual(prune.prunable(versions, referenced, self.today), ["v2026-11-30", "v2027-01-03"])

    def test_does_not_delete_young_versions(self):
        # 同じ月に何度も流しても、35 日たつまでは消さない
        versions = ["v2027-02-10", "v2027-02-20", "v2027-03-01", "v2027-03-03"]
        self.assertEqual(prune.prunable(versions, {"v2027-03-03"}, self.today), [])

    def test_referenced_versions(self):
        manifest = {"regions": [{"file": "v2027-03-03/japan.crr.gz"}, {"file": "v2026-12-03/andorra.crr.gz"}, {"file": "bad"}]}
        self.assertEqual(prune.referenced_versions(manifest), {"v2027-03-03", "v2026-12-03"})

    def test_old_runs(self):
        names = ["v2027-03-03", "v2026-11-30", "v2027-01-03", "v2027-02-03", "tmp"]
        self.assertEqual(prune.old_runs(names), ["v2026-11-30"])


if __name__ == "__main__":
    unittest.main()
