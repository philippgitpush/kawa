"""Exercise a fresh isolated debug install on an Android emulator."""

import argparse
from pathlib import Path
import re
import subprocess
import time


PACKAGE = 'com.philippgitpush.kawa.smoke'
APK = Path(__file__).resolve().parent / 'app/build/outputs/apk/debug/app-debug.apk'


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('serial')
    parser.add_argument('--aapt2', default='aapt2')
    args = parser.parse_args()
    if not re.fullmatch(r'emulator-\d+', args.serial):
        parser.error('Select an emulator serial from adb devices')
    if subprocess.check_output([args.aapt2, 'dump', 'packagename', APK], text=True).strip() != PACKAGE:
        parser.error('Build the isolated APK with :app:assembleDebug -PsmokeTest=true')

    def adb(*cmd):
        return subprocess.check_output(['adb', '-s', args.serial, *cmd], timeout=45, text=True)

    def launch(cold):
        if cold:
            adb('shell', 'am', 'force-stop', PACKAGE)
        status = adb('shell', 'am', 'start', '-W', '-n', PACKAGE + '/com.philippgitpush.kawa.MainActivity')
        if 'Status: ok' not in status:
            raise RuntimeError(status)
        for _ in range(5):
            time.sleep(1)
            windows = adb('shell', 'dumpsys', 'window')
            if not any('mCurrentFocus=' in line and PACKAGE + '/' in line for line in windows.splitlines()):
                continue
            stats = adb('shell', 'dumpsys', 'gfxinfo', PACKAGE)
            frames = re.search(r'Total frames rendered:\s*(\d+)', stats)
            if frames and int(frames[1]) > 0:
                print('cold' if cold else 'resume', re.findall(r'TotalTime: \d+', status), frames[1], 'frames')
                return
        raise RuntimeError('No focused app window with rendered frames after launch')

    if 'package:' + PACKAGE in adb('shell', 'pm', 'list', 'packages', PACKAGE).splitlines():
        parser.error('Smoke package already installed; refusing to replace existing data')
    adb('install', '--no-incremental', str(APK))
    try:
        launch(True)
        adb('shell', 'input', 'keyevent', 'KEYCODE_HOME')
        time.sleep(1)
        launch(False)
        launch(True)
        memory = adb('shell', 'dumpsys', 'meminfo', PACKAGE)
        print(*re.findall(r'TOTAL PSS:\s*\d+', memory), 'KiB')
    finally:
        adb('uninstall', PACKAGE)


if __name__ == '__main__':
    main()
