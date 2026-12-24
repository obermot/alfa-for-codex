import pathlib,tempfile,unittest,wave
from unittest.mock import patch
import vad_pilot as v
class Vad(unittest.TestCase):
    def test_balance(self):
        text='\n'.join(f'{i}\t{i}-{g}.wav\tword\tword\tx\t16000\t{g}' for i in range(20) for g in ('MALE','FEMALE'))
        r=v.balanced(text,{'0','1'},6);self.assertEqual(len(r),12);self.assertEqual(len({x[0] for x in r}),12);self.assertFalse({'0','1'}&{x[0] for x in r});self.assertEqual(sum(x[3]=='FEMALE' for x in r),6)
    def test_single_gender(self):
        text="\n".join(f"{i}\t{i}.wav\tword\tword\tx\t16000\tMALE" for i in range(20));r=v.balanced(text,{"0","1"});self.assertEqual(len(r),12);self.assertTrue(all(x[3]=="MALE" for x in r))
    def test_partial_gender(self):
        text="\n".join(f"{i}\t{i}.wav\tword\tword\tx\t16000\t"+("FEMALE" if i<3 else "MALE") for i in range(20));r=v.balanced(text,{"0"});self.assertEqual(len(r),12);self.assertEqual(sum(x[3]=="FEMALE" for x in r),2)
    def test_short(self):
        with self.assertRaises(ValueError):v.balanced('1\ta.wav\ta\ta\tx\t16000\tMALE',set())
    def test_negative(self):
        with tempfile.TemporaryDirectory() as d:
            p=pathlib.Path(d)/'a.wav';r=v.negative('uk','noise',p);h=r['sha256'];self.assertEqual(v.negative('uk','noise',p)['sha256'],h);self.assertEqual(r['reference'],'')
    def test_quiet(self):
        with tempfile.TemporaryDirectory() as d:
            p=pathlib.Path(d)/'a.wav';q=p.with_name('b.wav');v.pcm(p,[1000]*16000);r=v.variant(dict(id='uk-1',path=str(p),reference='слово'),q,'quiet');self.assertEqual(r['seconds'],1.5);self.assertEqual(r['parent_id'],'uk-1');self.assertEqual(r['reference'],'слово')
            with wave.open(str(q),'rb') as w:self.assertEqual(w.getnframes(),24000)
    def test_partial(self):
        self.assertFalse(v.summarize([])['vad/uk/holdout']['complete'])
    def test_wrong_input(self):
        with tempfile.TemporaryDirectory() as d:
            p=pathlib.Path(d)/'a.wav';p.write_bytes(b'bad')
            with self.assertRaisesRegex(ValueError,'input altered'):v.decode(p,p,{'path':str(p),'sha256':'0'*64},True)
    def test_missing_json(self):
        with tempfile.TemporaryDirectory() as d:
            p=pathlib.Path(d)/'a.wav';p.write_bytes(b'input');r={'path':str(p),'sha256':v.pilot.digest(p),'lang':'en','reference':''}
            with patch.object(v.subprocess,'run'):
                with self.assertRaises(FileNotFoundError):v.decode(p,p.parent,r,True)
    def test_reject_incomplete(self):
        with self.assertRaisesRegex(ValueError,'incomplete'):v.validate([],pathlib.Path('.'))
if __name__=='__main__':unittest.main()
