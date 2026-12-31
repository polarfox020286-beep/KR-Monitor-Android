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
        def fake(prompt,payload):
            return {"claims":[{"text":"Изменилось название [D99].","ids":["D1"]}]}
        with self.assertRaises(RuntimeError): s.draft([("А",1)],[("Б",1)],fake)
    def test_draft(self):
        def fake(prompt,payload):
            self.assertIn("before",payload[0])
            return {"claims":[{"text":"Форма А заменена формой Б","ids":["D1"]}]}
        text, changes, claims, sections=s.draft([("Форма А",2)],[("Форма Б",3)],fake)
        self.assertIn("[D1]",text)
        self.assertEqual(len(changes),1)
        self.assertEqual(sections,[{"claim_id":"C1","text":"Форма А заменена формой Б.","ids":["D1"]}])
    def test_redundant_inline_reference(self):
        result=s.claims_checked({"claims":[{"text":"Изменено [D1].","ids":["D1"]}]},{"D1"})
        self.assertEqual(result[0]["text"],"Изменено.")
    def test_selection_rejects_bad_ids(self):
        items=[{"claim_id":"C1","text":"А","ids":["D1"]}]
        for invalid in (["C2"],["C1","C1"],[]):
            with self.assertRaises(ValueError):s.selected_checked({"selected":invalid},items)
    def test_selection_retry(self):
        items=[{"claim_id":f"C{i}","text":f"Утверждение {i}","ids":[f"D{i}"]} for i in range(1,9)]
        replies=iter([{"selected":["C99"]},{"selected":["C7","C2"]}])
        selected=s.select_batch(items,lambda *_:next(replies))
        text,sections=s.format_summary(selected)
        self.assertEqual(text,"Утверждение 7. [D7] Утверждение 2. [D2]")
        self.assertEqual([x["claim_id"] for x in sections],["C7","C2"])
    def test_summary_never_creates_source(self):
        items=[{"claim_id":"C1","text":"Срок 10 дней заменён на 5 дней","ids":["D3","D5"]}]
        text,sections=s.format_summary(items)
        self.assertEqual(text,"Срок 10 дней заменён на 5 дней. [D3] [D5]")
        self.assertEqual(sections[0]["ids"],["D3","D5"])
    def test_identical_extracted(self):
        def fake(*args): raise AssertionError("Model should not be called")
        self.assertIn("не обнаружено",s.draft([("А",1)],[("А",2)],fake)[0])
    def test_reflow(self):
        old=[("Первый второй третий",1),("четвёртый пятый",2)]*50
        new=[("Первый второй",1),("третий четвёртый пятый",2)]*50
        self.assertEqual(s.differences(old,new),[])
    def test_large_unmatched_no_loss(self):
        before=[(" ".join(f"старое{i:05d}" for i in range(2500)),2)]
        after=[(" ".join(f"новое{i:05d}" for i in range(1700)),4)]
        changes=s.differences(before,after)
        self.assertGreater(len(changes),1)
        self.assertTrue(all(c["alignment"]=="unmatched_fragment" for c in changes))
        for side,source in (("before",before),("after",after)):
            expected=source[0][0].split()
            actual=[w for c in changes for w in c[side]["text"].split()]
            self.assertEqual(actual,expected)
        self.assertGreater(len(s.groups(changes)),1)
    def test_long_insertion_with_context(self):
        before=[("начало конец",8)]
        after=[("начало "+" ".join(f"добавлено{i}" for i in range(2000))+" конец",9)]
        d=s.differences(before,after)
        self.assertTrue(all(c["alignment"]=="unmatched_fragment" for c in d))
        self.assertEqual([w for c in d for w in c["after"]["text"].split()],after[0][0].split())
    def test_word_alignment_keeps_negation(self):
        a=[("Параметр неизменный",1)]*41+[("Применение не разрешено.",8)]
        b=[("Параметр неизменный",1)]*41+[("Применение разрешено.",9)]
        d=s.differences(a,b)
        self.assertEqual(len(d),1)
        self.assertIn("не разрешено",d[0]["before"]["text"])
        self.assertIn("разрешено",d[0]["after"]["text"])
        self.assertIn(8,d[0]["before"]["pages"])
        self.assertIn(9,d[0]["after"]["pages"])
    def test_hierarchical_partition(self):
        items=[{"text":"Текст"*170,"ids":[f"D{i}"]} for i in range(40)]
        batches=s.claim_batches(items)
        self.assertGreater(len(batches),1)
        self.assertEqual([x for b in batches for x in b],items)
if __name__=="__main__": unittest.main()
