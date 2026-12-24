import pathlib,tempfile,unittest,wave,struct
import gate_pilot as g
class Gate(unittest.TestCase):
    def test_empty(self):self.assertEqual(g.parse_segments('\nDetected 0 speech segments:\n'),[])
    def test_nonempty(self):self.assertEqual(g.parse_segments('Detected 1 speech segments:\nSpeech segment 0: start = 1.00, end = 22.00\n'),[[1.,22.]])
    def test_missing(self):
        with self.assertRaises(ValueError):g.parse_segments('error: invalid argument')
    def test_incomplete(self):
        with self.assertRaises(ValueError):g.parse_segments('Detected 1 speech segments:\n')
    def test_bad_range(self):
        with self.assertRaises(ValueError):g.parse_segments('Detected 1 speech segments:\nSpeech segment 0: start = 2.0, end = 1.0\n')
    def test_gain(self):
        with tempfile.TemporaryDirectory() as d:
            a=pathlib.Path(d)/'a.wav';b=a.with_name('b.wav');g.v.pcm(a,[0,100,-100]);self.assertEqual(g.amplify(a,b),10)
            with wave.open(str(b),'rb') as w:self.assertEqual(struct.unpack('<3h',w.readframes(3)),(0,1000,-1000))
            g.v.pcm(a,[0,32000,-32768]);self.assertEqual(g.amplify(a,b),1.)
            g.v.pcm(a,[0,0]);self.assertEqual(g.amplify(a,b),1.)
    def test_lock(self):
        a=[{'id':'x','sha256':'a'},{'id':'y','sha256':'b'}];self.assertEqual(g.fingerprint(a),g.fingerprint(a[::-1]));self.assertNotEqual(g.fingerprint(a),g.fingerprint(a[:1]))
    def test_partial(self):self.assertEqual(g.summary([{'mode':'gain','kind':'quiet','status':'ERROR'}])['gain/quiet']['ok'],0)
if __name__=='__main__':unittest.main()
