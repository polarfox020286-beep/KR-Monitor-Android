import sys
import json
import tempfile
from unittest.mock import patch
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
    def test_over_40_batches(self):
        changes=[{"id":f"D{i}","before":{"text":"А"*6500}} for i in range(1,52)]
        self.assertEqual(len(s.groups(changes)),51)
    def test_checkpoint_resume_no_reprocessing(self):
        a=[("Старое",1),("Совпадает",2),("Было",3)]
        b=[("Новое",1),("Совпадает",2),("Стало",3)]
        calls=[]
        def fake(prompt,payload):
            calls.extend(c["id"] for c in payload)
            return {"claims":[{"text":"Изменено","ids":[c["id"]]} for c in payload]}
        changes=s.differences(a,b)
        with tempfile.TemporaryDirectory() as tmp, patch.object(s,"groups",return_value=[[c] for c in changes]):
            path=Path(tmp)/"checkpoint.json"
            with self.assertRaises(s.ResumeRequired):
                s.draft(a,b,fake,path,{"pdf":"same"},max_new_batches=1)
            saved=json.loads(path.read_text())
            self.assertEqual(list(saved["completed"]),["1"])
            self.assertEqual(saved["status"],"incomplete")
            self.assertEqual(calls,["D1"])
            summary,_,claims,sections=s.draft(a,b,fake,path,{"pdf":"same"})
            self.assertEqual(calls,["D1","D2"])
            self.assertEqual(len(claims),2)
            self.assertEqual(len(sections),2)
            self.assertIn("[D2]",summary)
            with self.assertRaises(ValueError):
                s.draft(a,b,fake,path,{"pdf":"different"})
            self.assertEqual(calls,["D1","D2"])
    def test_checkpoint_corruption(self):
        batch=[{"id":"D1"}]
        with tempfile.TemporaryDirectory() as tmp:
            path=Path(tmp)/"checkpoint.json"
            cp=s.Checkpoint(path,{"pair":"1"},[batch])
            cp.put(1,batch,[{"text":"Изменено","ids":["D1"]}])
            data=json.loads(path.read_text())
            data["completed"]["1"]["claims"][0]["ids"]=["D99"]
            path.write_text(json.dumps(data))
            with self.assertRaises(ValueError):s.Checkpoint(path,{"pair":"1"},[batch])
    def test_split_failed_batch(self):
        calls=[]
        def fake(prompt,payload):
            calls.append(len(payload))
            if len(payload)>1:return {"claims":[{"text":"Неверно","ids":["D99"]}]}
            return {"claims":[{"text":"Изменено","ids":[payload[0]["id"]]}]}
        claims=s.extract_batch([{"id":"D1"},{"id":"D2"}],fake)
        self.assertEqual(calls,[2,2,1,1])
        self.assertEqual([x["ids"] for x in claims],[["D1"],["D2"]])
    def test_no_final_file_when_stage_incomplete(self):
        with tempfile.TemporaryDirectory() as tmp:
            out=Path(tmp)/"reports"
            meta={"pages":1,"without_text":[]}
            with patch.object(s,"extract",side_effect=[([("Было",1)],meta),([("Стало",1)],meta)]), patch.object(s,"sha",side_effect=["a","b"]), patch.object(s,"draft",side_effect=s.ResumeRequired("pause")):
                with self.assertRaises(s.ResumeRequired):s.record("1_1","1_2","old","new",out)
            self.assertFalse(out.exists())
    def test_long_valid_claim_preserved(self):
        full="Проверяемый факт. "*80
        full=full.strip()
        self.assertGreater(len(full),900)
        c=s.claims_checked({"claims":[{"text":full,"ids":["D1"]}]},{"D1"})
        self.assertEqual(c[0]["text"],full)
        with self.assertRaisesRegex(ValueError,"exceeds"):
            s.claims_checked({"claims":[{"text":"А"*3601,"ids":["D1"]}]},{"D1"})
    def test_single_evidence_format_retry(self):
        prompts=[]
        def fake(prompt,payload):
            prompts.append(prompt)
            if len(prompts)==1:return {"claims":[{"text":123,"ids":["D1"]}]}
            return {"claims":[{"text":"Исправленное утверждение","ids":["D1"]}]}
        got=s.extract_batch([{"id":"D1"}],fake)
        self.assertEqual(got,[{"text":"Исправленное утверждение","ids":["D1"]}])
        self.assertEqual(prompts[0],s.SYSTEM)
        self.assertIn(s.RETRY_FORMAT,prompts[1])
    def test_bounded_selection_reduces_small_group(self):
        items=[{"claim_id":"C1","text":"А","ids":["D1"]},{"claim_id":"C2","text":"Б","ids":["D2"]}]
        seen=[]
        def fake(prompt,payload):
            seen.append(prompt)
            return {"selected":["C2"]}
        self.assertEqual(s.select_batch(items,fake,limit=1),[items[1]])
        self.assertIn("не более 1",seen[0])
    def test_timeout_splits_independent_evidence(self):
        calls=[]
        def fake(prompt,payload):
            calls.append([c["id"] for c in payload])
            if len(payload)>1:raise TimeoutError("slow")
            return {"claims":[{"text":"Изменено","ids":[payload[0]["id"]]}]}
        result=s.extract_batch([{"id":"D1"},{"id":"D2"}],fake)
        self.assertEqual(calls,[["D1","D2"],["D1"],["D2"]])
        self.assertEqual([x["ids"] for x in result],[["D1"],["D2"]])

    def test_timeout_single_item_retries_without_truncating(self):
        batch=[{"id":"D1","before":{"text":"Условие и отрицание"},"after":{"text":"Условие"}}]
        calls=[]
        def fake(prompt,payload):
            calls.append(payload)
            if len(calls)<3:raise TimeoutError("slow")
            return {"claims":[{"text":"Изменено условие","ids":["D1"]}]}
        self.assertEqual(len(s.extract_batch(batch,fake)),1)
        self.assertEqual(calls,[batch,batch,batch])

    def test_timeout_exhausted_does_not_invent_report(self):
        calls=[]
        def fake(prompt,payload):
            calls.append(payload)
            raise TimeoutError("slow")
        with self.assertRaises(RuntimeError):
            s.draft([("А",1)],[("Б",1)],fake)
        self.assertEqual(len(calls),3)

    def test_selection_retries_timeout(self):
        items=[{"claim_id":f"C{i}","text":"Текст","ids":["D1"]} for i in range(1,8)]
        calls=[]
        def fake(prompt,payload):
            calls.append(payload)
            if len(calls)<3:raise TimeoutError("slow")
            return {"selected":["C3"]}
        self.assertEqual(s.select_batch(items,fake),[items[2]])
        self.assertEqual(len(calls),3)

    def test_request_deadline_pause_preserves_completed_batch(self):
        a=[("Старое",1),("Совпадает",2),("Было",3)]
        b=[("Новое",1),("Совпадает",2),("Стало",3)]
        changes=s.differences(a,b)
        with tempfile.TemporaryDirectory() as tmp, patch.object(s,"groups",return_value=[[c] for c in changes]):
            path=Path(tmp)/"checkpoint.json"
            clock=[0]
            def fake(prompt,payload):
                if payload[0]["id"]=="D2":
                    clock[0]=1000
                    raise TimeoutError("slow")
                return {"claims":[{"text":"Изменено","ids":["D1"]}]}
            with patch.object(s.time,"monotonic",side_effect=lambda:clock[0]):
                with self.assertRaises(s.ResumeRequired):
                    s.draft(a,b,fake,path,{"pdf":"same"},deadline=900)
            self.assertEqual(list(json.loads(path.read_text())["completed"]),["1"])

    def test_model_timeout_default(self):
        self.assertEqual(s.MODEL_TIMEOUT_SECONDS,900)
        with patch.object(s.urllib.request,"urlopen",side_effect=TimeoutError("slow")) as call:
            with self.assertRaises(TimeoutError):s.infer(s.SYSTEM,[{"id":"D1","before":{}}])
        self.assertEqual(call.call_args.kwargs["timeout"],900)

    def test_http_503_is_retryable_but_400_is_not(self):
        for status,expected in [(503,s.ModelUnavailable),(400,s.urllib.error.HTTPError)]:
            error=s.urllib.error.HTTPError("http://127.0.0.1",status,"test",{},None)
            with patch.object(s.urllib.request,"urlopen",side_effect=error):
                with self.assertRaises(expected):
                    s.infer(s.SYSTEM,[{"id":"D1","before":{}}])

    def test_service_retry_same_payload(self):
        calls=[]
        def fake(prompt,payload):
            calls.append(payload)
            if len(calls)<3:raise s.ModelUnavailable("HTTP 503")
            return {"claims":[{"text":"Изменено","ids":["D1"]}]}
        with patch.object(s.time,"sleep") as pause:
            result=s.draft([("А",1)],[("Б",1)],fake)
        self.assertEqual(len(result[2]),1)
        self.assertEqual(calls,[calls[0]]*3)
        self.assertEqual([x.args[0] for x in pause.call_args_list],[10,20])

    def test_service_exhaustion_preserves_checkpoint(self):
        a=[("Старое",1),("Совпадает",2),("Было",3)]
        b=[("Новое",1),("Совпадает",2),("Стало",3)]
        changes=s.differences(a,b)
        def fake(prompt,payload):
            if payload[0]["id"]=="D2":raise s.ModelUnavailable("HTTP 503")
            return {"claims":[{"text":"Изменено","ids":["D1"]}]}
        with tempfile.TemporaryDirectory() as tmp, patch.object(s,"groups",return_value=[[c] for c in changes]), patch.object(s.time,"sleep"):
            path=Path(tmp)/"checkpoint.json"
            with self.assertRaises(s.ResumeRequired):s.draft(a,b,fake,path,{"pdf":"same"})
            self.assertEqual(list(json.loads(path.read_text())["completed"]),["1"])

    def test_loopback_port_selection(self):
        with patch.dict(s.os.environ,{"KR_AI_PORT":"8091"}), patch.object(s.urllib.request,"urlopen",side_effect=TimeoutError) as call:
            with self.assertRaises(TimeoutError):s.infer(s.SYSTEM,[{"id":"D1","before":{}}])
        self.assertEqual(call.call_args.args[0].full_url,"http://127.0.0.1:8091/v1/chat/completions")

    def test_explicit_length_response_increases_budget(self):
        import io
        calls=[]
        def fake_http(req,timeout):
            data=json.loads(req.data)
            calls.append((data["max_tokens"],timeout,data["messages"]))
            if len(calls)<3:
                answer={"choices":[{"finish_reason":"length","message":{"content":"partial"}}]}
            else:
                answer={"choices":[{"finish_reason":"stop","message":{"content":json.dumps({"claims":[{"text":"Изменено","ids":["D1"]}]})}}]}
            return io.BytesIO(json.dumps(answer).encode())
        with patch.object(s.urllib.request,"urlopen",side_effect=fake_http):
            result=s.draft([("А",1)],[("Б",1)],s.infer)
        self.assertEqual(len(result[2]),1)
        self.assertEqual([x[0] for x in calls],[1200,2400,3600])
        self.assertEqual([x[1] for x in calls],[900,1800,1800])
        self.assertEqual([x[2][1]["content"] for x in calls],[calls[0][2][1]["content"]]*3)
        self.assertIn(s.LENGTH_RETRY,calls[1][2][0]["content"])

    def test_exhausted_length_never_uses_partial_response(self):
        import io
        calls=[]
        def fake_http(req,timeout):
            calls.append(json.loads(req.data)["max_tokens"])
            answer={"choices":[{"finish_reason":"length","message":{"content":json.dumps({"claims":[{"text":"Неполный ответ","ids":["D1"]}]})}}]}
            return io.BytesIO(json.dumps(answer).encode())
        with patch.object(s.urllib.request,"urlopen",side_effect=fake_http):
            with self.assertRaises(RuntimeError):s.draft([("А",1)],[("Б",1)],s.infer)
        self.assertEqual(calls,[1200,2400,3600])

    def test_selection_token_budgets_are_distinct(self):
        import io
        payload=[{"claim_id":"C1","text":"А","ids":["D1"]}]
        response={"choices":[{"finish_reason":"stop","message":{"content":json.dumps({"selected":["C1"]})}}]}
        with patch.object(s.urllib.request,"urlopen",return_value=io.BytesIO(json.dumps(response).encode())) as call:
            self.assertEqual(s.infer(s.SELECTION,payload,tokens=512),{"selected":["C1"]})
        self.assertEqual(json.loads(call.call_args.args[0].data)["max_tokens"],512)

    def test_unknown_finish_reason_not_treated_as_length(self):
        import io
        with patch.object(s.urllib.request,"urlopen",return_value=io.BytesIO(b'{"choices":[{"finish_reason":"error","message":{"content":"partial"}}]}')):
            with self.assertRaisesRegex(ValueError,"finish_reason='error'") as caught:
                s.infer(s.SYSTEM,[{"id":"D1","before":{}}])
        self.assertNotIsInstance(caught.exception,s.OutputLimitReached)

if __name__=="__main__": unittest.main()
