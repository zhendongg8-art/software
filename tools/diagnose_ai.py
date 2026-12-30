"""Explicit real-device AI diagnosis. Only synthetic content is sent.

Build :app:assembleDebugAndroidTest, then run:
python tools/diagnose_ai.py --serial DEVICE_SERIAL [--check-ui] [--compare-configured-key]
The last option compares a digest locally; no credential value is printed.
"""
import argparse
import hashlib
import os
from pathlib import Path
import re
import subprocess
import sys

parser = argparse.ArgumentParser()
parser.add_argument('--serial', required=True)
parser.add_argument('--check-ui', action='store_true')
parser.add_argument('--compare-configured-key', action='store_true')
args = parser.parse_args()
root = Path(__file__).resolve().parents[1]
adb = [str(Path(os.environ['LOCALAPPDATA']) / 'Android/Sdk/platform-tools/adb.exe'), '-s', args.serial]
test_apk = root / 'app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk'
subprocess.run(adb + ['install', '-r', str(test_apk)], check=True)
classes = 'com.example.studyflow.PhoneAiDiagnosticsTest'
if args.check_ui:
    classes += ',com.example.studyflow.RealPhoneLearningFlowTest'
arguments = ['shell', 'am', 'instrument', '-w', '-r', '-e', 'class', classes, '-e', 'phoneAiDiagnostics', 'true']
key = os.environ.get('STUDYFLOW_BAILIAN_KEY', '')
if args.compare_configured_key:
    if not key:
        raise SystemExit('STUDYFLOW_BAILIAN_KEY is unavailable for comparison.')
    arguments += ['-e', 'expectedKeyHash', hashlib.sha256(key.encode()).hexdigest()]
result = subprocess.run(adb + arguments + ['cn.csu.studyflow.test/androidx.test.runner.AndroidJUnitRunner'], capture_output=True, timeout=180)
output = (result.stdout + result.stderr).decode('utf-8', 'replace')
if key:
    output = output.replace(key, '<REDACTED>')
output = re.sub(r'sk-[A-Za-z0-9_-]+', '<REDACTED>', output)
folder = root / 'build/diagnostics'
folder.mkdir(exist_ok=True)
report = folder / 'ai-device-check.log'
report.write_text(output, encoding='utf-8')
for line in output.splitlines():
    if line.startswith(('INSTRUMENTATION_STATUS: test=', 'OK (', 'FAILURES!!!', 'Tests run:')):
        print(line)
print('Report:', report)
if result.returncode or 'FAILURES!!!' in output or 'OK (' not in output:
    sys.exit(1)
