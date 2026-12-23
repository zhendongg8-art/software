"""Run debug APK checks on a selected device; optional private credential injection.

Usage: python tools/verify_device.py --serial emulator-5554 --live
Reads STUDYFLOW_BAILIAN_KEY from the environment only with --live.
Never writes the key into code, APKs, logs or command-line arguments.
"""
import argparse
import os
from pathlib import Path
import subprocess
import sys

root = Path(__file__).resolve().parents[1]
parser = argparse.ArgumentParser()
parser.add_argument('--serial', default='emulator-5554')
parser.add_argument('--live', action='store_true')
args = parser.parse_args()
sdk = Path(os.environ.get('LOCALAPPDATA', '')) / 'Android' / 'Sdk'
adb = sdk / 'platform-tools' / 'adb.exe'
command = [str(adb), '-s', args.serial]
for apk in ['app/build/outputs/apk/debug/app-debug.apk', 'app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk']:
    subprocess.run(command + ['install', '-r', str(root / apk)], check=True)
subprocess.run(command + ['shell', 'pm', 'grant', 'cn.csu.studyflow', 'android.permission.RECORD_AUDIO'], check=True, capture_output=True)
credential_path = 'no_backup/one-time-qa-key'
retrieval_credential_path = 'no_backup/retrieval-once-key'
try:
    if args.live:
        key = os.environ.get('STUDYFLOW_BAILIAN_KEY', '')
        if not key.startswith('sk-'):
            raise SystemExit('STUDYFLOW_BAILIAN_KEY is absent or not a Bailian API key.')
        subprocess.run(command + ['shell', 'run-as', 'cn.csu.studyflow', 'mkdir', '-p', 'no_backup'], check=True, capture_output=True)
        for private_path in [credential_path, retrieval_credential_path]:
            result = subprocess.run(command + ['shell', '-T', 'run-as', 'cn.csu.studyflow', 'sh', '-c', "'cat > " + private_path + "'"], input=key.encode(), capture_output=True)
            if result.returncode:
                raise SystemExit('Private credential setup failed; no value was logged.')
        del key
    result = subprocess.run(command + ['shell', 'am', 'instrument', '-w', '-r', 'cn.csu.studyflow.test/androidx.test.runner.AndroidJUnitRunner'], capture_output=True, encoding='utf-8', errors='replace')
    report = root / 'build' / 'device-tests.log'
    report.parent.mkdir(exist_ok=True)
    report.write_text(result.stdout + '\n' + result.stderr, encoding='utf-8')
    for line in result.stdout.splitlines():
        if line.startswith(('INSTRUMENTATION_STATUS: test=', 'OK (', 'FAILURES!!!', 'Tests run:', 'INSTRUMENTATION_FAILED')):
            print(line)
    print('Report:', report)
    if result.returncode or 'FAILURES!!!' in result.stdout or 'INSTRUMENTATION_FAILED' in result.stdout or 'OK (' not in result.stdout:
        sys.exit(1)
finally:
    subprocess.run(command + ['shell', 'run-as', 'cn.csu.studyflow', 'rm', '-f', credential_path, retrieval_credential_path], capture_output=True)
