import sys
import unittest
from pathlib import Path
sys.path.insert(0,str(Path(__file__).resolve().parents[1]/"scripts"))
import kr_ai_summary as s

class TestSummary(unittest.TestCase):
    def test_pair(self):
        self.assertEqual(s.pair("12_1","12_2"),"12_1__12_2")
        for a,b in [("12_2","12_1"),("12_1","13_2"),("../1","12_2")]:
            with self.assertRaises(ValueError): s.pair(a,b)
    def test_diff_evidence(self):
        a=[("Контроль",1),("Форма А",2),("Итог",3)]
        b=[("Контроль",1),("Форма Б",4),("Итог",5)]
        d=s.differences(a,b)
        self.assertEqual(len(d),1)
        self.assertEqual(d[0]["before"]["pages"],[2])
        self.assertEqual(d[0]["after"]["pages"],[4])
        self.assertEqual(d[0]["before"]["text"],"Форма А")
    def test_unknown_reference(self):
        with self.assertRaises(ValueError):
            s.claims_checked({"claims":[{"text":"текст","ids":["D2"]}]},{"D1"})
    def test_over_budget(self):
        with self.assertRaises(ValueError):
            s.groups([{"id":"D1","before":{"text":"А"*11000}}])
    def test_not_silently_truncated(self):
        a=[("А",1)]
        b=[("Б",1)]
        def fake(prompt,payload):
            if isinstance(payload[0],dict) and "before" in payload[0]:
                return {"claims":[{"text":"Изменилось название","ids":["D1"]}]}
            return {"summary":"Название изменилось [D99]."}
        with self.assertRaises(ValueError): s.draft(a,b,fake)
    def test_draft(self):
        def fake(prompt,payload):
            if "before" in payload[0]:
                return {"claims":[{"text":"Форма А заменена формой Б","ids":["D1"]}]}
            return {"summary":"Форма А заменена формой Б [D1]."}
        text, changes, claims=s.draft([("Форма А",2)],[("Форма Б",3)],fake)
        self.assertIn("[D1]",text)
        self.assertEqual(len(changes),1)
    def test_identical_extracted(self):
        def fake(*args): raise AssertionError("Model should not be called")
        self.assertIn("не обнаружено",s.draft([("А",1)],[("А",2)],fake)[0])
if __name__=="__main__": unittest.main()
