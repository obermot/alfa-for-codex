import hashlib,pathlib,tempfile,unittest,wave,struct
import tts_pilot as t
class Test(unittest.TestCase):
    def test_card_ru(self):
        self.assertTrue(t.card_ok('ru','CC0. Finetuned from rdh'))
        self.assertFalse(t.card_ok('ru','CC0, fine-tuned from lessac'))
    def test_card_uk_en(self):
        self.assertTrue(t.card_ok('uk','Apache 2.0. trained from scratch'))
        self.assertTrue(t.card_ok('en','Public domain. Trained from scratch'))
    def test_card_noncommercial(self):self.assertFalse(t.card_ok('en','Public domain from scratch non-commercial'))
    def test_texts(self):self.assertEqual([len(x) for x in t.TEXT.values()],[6,6,6])
    def test_verify(self):
        with tempfile.TemporaryDirectory() as d:
            p=pathlib.Path(d)/'a';p.write_bytes(b'abc');m={'size':3,'oid':hashlib.sha1(b'blob 3\0abc').hexdigest()};self.assertEqual(t.verify(p,m,3)['bytes'],3)
            with self.assertRaises(ValueError):t.verify(p,{'size':3,'lfs':{'size':3,'oid':'0'*64}},3)
    def test_wav(self):
        with tempfile.TemporaryDirectory() as d:
            p=pathlib.Path(d)/'a.wav'
            def make(v):
                with wave.open(str(p),'wb') as w:w.setparams((1,2,16000,0,'NONE','not compressed'));w.writeframes(struct.pack('<1600h',*([v]*1600)))
            make(1000);self.assertEqual(t.wav_metrics(p)['seconds'],.1);make(0)
            with self.assertRaises(ValueError):t.wav_metrics(p)
if __name__=='__main__':unittest.main()
