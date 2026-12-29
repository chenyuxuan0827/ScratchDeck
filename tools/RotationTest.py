from pathlib import Path
import xml.etree.ElementTree as ET
main = Path(__file__).resolve().parents[1] / 'app/src/main'
activity = ET.parse(main/'AndroidManifest.xml').find('application/activity')
a = '{http://schemas.android.com/apk/res/android}'
assert activity.get(a+'screenOrientation','unspecified') in ['unspecified','fullUser','user'], 'portrait-only lock'
assert set('orientation screenSize smallestScreenSize'.split()) <= set(activity.get(a+'configChanges','').split('|')), 'rotation would restart the engine'
print('PASS rotation policy')
board=(main/'java/com/nous/scratchdeck/ConsoleView.java')
assert board.exists() and 'ConsoleView' in (main/'res/layout/activity_main.xml').read_text(), 'responsive mixer is not mounted'
code=board.read_text()
assert 'new ConsolePlan(' in code and 'new WaveformView(' in code and 'new Turntable(' in code
print('PASS dual console wiring')
