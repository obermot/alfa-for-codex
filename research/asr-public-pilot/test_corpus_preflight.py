import json, pathlib, tempfile, unittest
from unittest.mock import patch
import pilot, corpus_preflight as c

class Corpus(unittest.TestCase):
    def test_quote_literal(self):
        s='1\ta.wav\t"Quoted phrase\tquoted phrase\tx\t16000\tMALE\n2\tb.wav\tOther\tother\tx\t16000\tFEMALE\n'
        self.assertEqual({r[0] for r in c.select_rows(s,2)},{'1','2'})
    def test_unchanged_normal_selection(self):
        s=''.join(f'{i}\t{i}.wav\tText\ttext\tx\t16000\tMALE\n' for i in range(20))
        self.assertEqual(pilot.select_rows(s,12),c.select_rows(s,12))
    def test_crlf_blank(self):
        self.assertEqual(c.select_rows('1\ta.wav\tA\ta\tx\t16000\tMALE\r\n\r\n',1)[0][0],'1')
    def test_bad_fields(self):
        with self.assertRaisesRegex(ValueError,'line=1 columns=2'):c.select_rows('a\tb',1)
    def test_bad_name(self):
        with self.assertRaisesRegex(ValueError,'invalid filename'):c.select_rows('1\t../a.wav\tA\ta\tx\t16000\tMALE',1)
    def test_short(self):
        with self.assertRaisesRegex(ValueError,'insufficient'):c.select_rows('1\ta.wav\tA\ta\tx\t100\tMALE',1)
    def test_cached(self):
        with tempfile.TemporaryDirectory() as d:
            p=pathlib.Path(d)/'a';p.write_bytes(b'abc')
            with patch.object(pilot,'checked',side_effect=AssertionError('network')):
                self.assertEqual(c.checked_cached('x',p,pilot.digest(p),3),p)
                with self.assertRaisesRegex(ValueError,'integrity'):c.checked_cached('x',p,'0'*64,3)
    def test_incomplete_manifest(self):
        with tempfile.TemporaryDirectory() as d:
            p=pathlib.Path(d);(p/'prepared.json').write_text(json.dumps([[],[]]))
            with self.assertRaisesRegex(ValueError,'incomplete'):c.prepared(p)
    def test_tampered_audio(self):
        with tempfile.TemporaryDirectory() as d:
            p=pathlib.Path(d);a=p/'a';a.write_bytes(b'abc');rows=[{'id':str(i),'path':str(a),'sha256':pilot.digest(a)} for i in range(42)];(p/'prepared.json').write_text(json.dumps([rows,[]]));self.assertEqual(len(c.prepared(p)[0]),42);a.write_bytes(b'changed')
            with self.assertRaisesRegex(ValueError,'integrity'):c.prepared(p)
if __name__=='__main__': unittest.main()
