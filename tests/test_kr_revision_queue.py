import sys
import unittest
from pathlib import Path
sys.path.insert(0,str(Path(__file__).resolve().parents[1]/"scripts"))
import kr_revision_queue as q
def rows(*ids): return [{"id":x,"title":"test "+x} for x in ids]
class QueueTest(unittest.TestCase):
    def test_existing_transition_not_new_topic(self):
        r=q.detect(rows("1_1","2_1"),rows("1_3","2_1","3_1"))
        self.assertEqual([(i["old_id"],i["new_id"]) for i in r],[("1_1","1_3")])
    def test_deduplicate_and_preserve(self):
        r=q.detect(rows("1_1"),rows("1_2"))
        r[0]["status"]="review_required"
        self.assertEqual(q.merge(r,q.detect(rows("1_1"),rows("1_2")))[0]["status"],"review_required")
        self.assertEqual(len(q.merge(r,r)),1)
    def test_no_downgrade(self):
        self.assertEqual(q.detect(rows("1_2"),rows("1_1")),[])
    def test_reject_duplicate_and_shrink(self):
        with self.assertRaises(ValueError):q.detect(rows("1_1","1_2"),rows("1_3"))
        with self.assertRaises(ValueError):q.detect(rows("1_1","2_1"),rows("1_2"))
if __name__=="__main__":unittest.main()
