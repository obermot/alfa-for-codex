import hashlib, json, pathlib, tempfile, unittest
from unittest.mock import patch
import download_policy as d

class Transport(unittest.TestCase):
    archive='data/ru_ru/audio/test.tar.gz'
    def test_larger_than_old_limit(self):
        self.assertEqual(d.checked_size({'size':500000001,'lfs':{'size':500000001}},self.archive),500000001)
    def test_over_budget(self):
        with self.assertRaises(ValueError): d.checked_size({'size':d.MAX_AUDIO_ARCHIVE+1},self.archive)
    def test_tsv_budget(self):
        with self.assertRaises(ValueError): d.checked_size({'size':d.MAX_TSV+1},'data/ru_ru/test.tsv')
    def test_invalid_size(self):
        for val in (None,0,-1,True,'12'):
            with self.subTest(val=val),self.assertRaises(ValueError): d.checked_size({'size':val},self.archive)
    def test_metadata_disagreement(self):
        with self.assertRaises(ValueError): d.checked_size({'size':10,'lfs':{'size':11}},self.archive)
    def fixture(self, payload, expected, size=3, lfs=True):
        with tempfile.TemporaryDirectory() as td:
            root=pathlib.Path(td)
            m={'path':self.archive,'size':size,'oid':'unused'}
            if lfs: m['lfs']={'size':size,'oid':expected}
            else: m['oid']=expected
            def metadata(url,path,limit): path.write_text(json.dumps([m]))
            def download(url,path,limit):
                self.assertEqual(limit,size);path.parent.mkdir(parents=True);path.write_bytes(payload)
            with patch.object(d.pilot,'get',metadata),patch.object(d,'download_exact',download):
                _,r=d.fleurs_file(self.archive,root);return r
    def test_valid_lfs(self):
        self.assertEqual(self.fixture(b'abc',hashlib.sha256(b'abc').hexdigest())['bytes'],3)
    def test_hash_mismatch(self):
        with self.assertRaisesRegex(ValueError,'LFS hash'): self.fixture(b'abc','0'*64)
    def test_truncated(self):
        with self.assertRaisesRegex(ValueError,'size mismatch'): self.fixture(b'ab','0'*64)
    def test_git_blob(self):
        h=hashlib.sha1(b'blob 3\0abc').hexdigest();self.assertEqual(self.fixture(b'abc',h,lfs=False)['upstream'],h)

if __name__=='__main__':unittest.main()
