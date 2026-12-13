import hashlib,io,pathlib,tempfile,unittest,urllib.error
from unittest.mock import patch
from reproduce import download_aar

class ExactArtifactDownload(unittest.TestCase):
    def setUp(self):
        self.tmp=tempfile.TemporaryDirectory();self.addCleanup(self.tmp.cleanup)
        self.dest=pathlib.Path(self.tmp.name)/'test.aar'
        self.spec={'url':'https://primary.invalid/file','mirrors':['https://mirror.invalid/file'],
            'sha256':hashlib.sha256(b'expected artifact').hexdigest()}
    def test_transient_primary_can_use_listed_mirror_only_with_same_digest(self):
        def response(url,**kwargs):
            if url==self.spec['url']:raise urllib.error.HTTPError(url,429,'rate limit',{},None)
            return io.BytesIO(b'expected artifact')
        with patch('reproduce.urllib.request.urlopen',side_effect=response),patch('reproduce.time.sleep'):
            result=download_aar(self.spec,self.dest)
        self.assertEqual(self.spec['mirrors'][0],result['url'])
        self.assertEqual(b'expected artifact',self.dest.read_bytes())
    def test_digest_mismatch_never_falls_back_or_accepts_another_binary(self):
        with patch('reproduce.urllib.request.urlopen',return_value=io.BytesIO(b'wrong artifact')) as fetch:
            with self.assertRaisesRegex(ValueError,'checksum'):download_aar(self.spec,self.dest)
        self.assertEqual(1,fetch.call_count)
    def test_authorization_error_is_not_retried_or_redirected(self):
        error=urllib.error.HTTPError(self.spec['url'],401,'authorization',{},None)
        with patch('reproduce.urllib.request.urlopen',side_effect=error) as fetch:
            with self.assertRaises(urllib.error.HTTPError):download_aar(self.spec,self.dest)
        self.assertEqual(1,fetch.call_count)

if __name__=='__main__':unittest.main()
