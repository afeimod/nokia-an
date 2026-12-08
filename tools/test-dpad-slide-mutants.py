#!/usr/bin/env python3
"""Prove D-pad regression sensitivity with compiling, isolated source mutants.

Runs the unmodified test-dpad-slide.py against a snapshot of production input
sources. Only disposable copies of MainActivity.java are mutated; repository
files are never changed. A mutant counts as killed only after javac succeeds,
Java executes the existing contracts, and a relevant real assertion fails.
Compiler failures, extraction failures and other process errors are failures of
this mutation runner, not evidence that the regression caught an old behavior.
"""
from pathlib import Path
import hashlib
import importlib.util
import re
import subprocess
import sys
import tempfile

ROOT = Path(__file__).resolve().parents[1]
TEST = ROOT / 'tools/test-dpad-slide.py'
JAVA = Path('app/src/main/java/com/nokia/ultra')
INPUTS = ('MainActivity.java', 'HandsetModel.java', 'KeyMap.java',
          'PowerButton.java', 'HandsetPressMotion.java', 'TaskPolicy.java',
          'FramelessLayout.java', 'ExternalGamepad.java')


def once(text, old, new):
    assert text.count(old) == 1, f'Expected one mutation target, found {text.count(old)}: {old}'
    return text.replace(old, new, 1)


def release_only(source, route, extract):
    """Restore the old per-route MOVE loop, leaving the other routes intact."""
    title = route.capitalize()
    if route == 'mrp':
        title = 'Mrp'
    signature = f'private boolean handle{title}Touch(MotionEvent event)'
    original = extract(source, signature)
    call = re.compile(r'moveTouchContacts\(event,\s*' + route + r'TouchKeys,\s*' +
                      route + r'DirectionPointers,\s*index\s*->\s*begin' + title +
                      r'Touch\(event,\s*index\),\s*this::release' + title + r'Touch\);')
    old_loop = f'''for (Integer pointer : new ArrayList<>({route}TouchKeys.keySet())) {{
          int index = event.findPointerIndex(pointer);
          if (index < 0 || !{route}TouchKeys.get(pointer).equals(touchKeyAt(
              (event.getX(index) - ox) / scale, (event.getY(index) - oy) / scale)))
            release{title}Touch(pointer);
        }}'''
    changed, count = call.subn(old_loop, original)
    assert count == 1, f'Missing unique shared MOVE call for {route}: {count}'
    return once(source, original, changed)


def fallback_release_only(source, extract):
    """Keep direction DOWN intact but restore MOVE cancellation with no retarget."""
    original = extract(source, 'public boolean onTouchEvent(android.view.MotionEvent e)')
    move_start = original.index('case MotionEvent.ACTION_MOVE:')
    move_end = original.index('case MotionEvent.ACTION_POINTER_UP:', move_start)
    replacement = '''case MotionEvent.ACTION_MOVE:
          if (holding && !pressed.equals(touchKeyAt(x, y))) cancelHold();
          return true;
        '''
    changed = original[:move_start] + replacement + original[move_end:]
    return once(source, original, changed)


def browser_reject_duplicate(source, extract):
    """Restore the old refusal to record another finger on a held logical key."""
    original = extract(source, 'private void beginBrowserTouch(MotionEvent event, int index)')
    changed = once(original,
                   'browserTouchKeys.containsKey(pointer)) return;',
                   'browserTouchKeys.containsKey(pointer) || browserTouchKeys.containsValue(key)) return;')
    return once(source, original, changed)


def execute(folder, test_bytes, snapshot, source):
    for name, content in snapshot.items():
        path = folder / JAVA / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes(source.encode('utf-8') if name == 'MainActivity.java' else content)
    test_path = folder / 'tools/test-dpad-slide.py'
    test_path.parent.mkdir(parents=True, exist_ok=True)
    test_path.write_bytes(test_bytes)
    (test_path.parent / 'frameless_host_test_support.py').write_bytes(
        (ROOT / 'tools/frameless_host_test_support.py').read_bytes())
    return subprocess.run([sys.executable, str(test_path)], cwd=folder,
                          capture_output=True, text=True, timeout=60)


def require_runtime_failure(name, result, contract):
    output = result.stdout + '\n' + result.stderr
    if result.returncode == 0:
        raise AssertionError(f'{name}: mutant survived all D-pad contracts\n{output}')
    # FAIL lines are emitted only by the Java contract runner catching an
    # AssertionError. Also demand its final Java failure and execution summary.
    failures = [line for line in output.splitlines() if line.startswith('FAIL ')]
    summary = re.search(r'FAILED: (\d+) production Shell contracts; (\d+) assertions; (\d+) failures', output)
    compiler_error = re.search(r'\.java:\d+: error:', output)
    relevant = [line for line in failures if contract in line]
    if (compiler_error or not summary or not relevant
            or 'java.lang.AssertionError:' not in output):
        raise AssertionError(f'{name}: no proven relevant runtime assertion; '
                             f'compile/extraction/process errors do not count\n{output}')
    print(f'KILLED {name}: {summary[3]} real contract failures; {relevant[0]}', flush=True)


def main():
    # Snapshot all inputs once, including a possibly independently maintained
    # END-aware extraction harness. Never edit or rewrite that repository test.
    test_bytes = TEST.read_bytes()
    snapshot = {name: (ROOT / JAVA / name).read_bytes() for name in INPUTS}
    source = snapshot['MainActivity.java'].decode('utf-8')
    specification = importlib.util.spec_from_file_location('dpad_slide_contracts', TEST)
    harness = importlib.util.module_from_spec(specification)
    specification.loader.exec_module(harness)
    extract = harness.block
    print('Snapshot MainActivity SHA256:', hashlib.sha256(snapshot['MainActivity.java']).hexdigest(), flush=True)
    print('Snapshot regression SHA256:', hashlib.sha256(test_bytes).hexdigest(), flush=True)
    mutants = []
    for route in ('runtime', 'browser', 'brick', 'mrp'):
        mutants.append((f'{route}-old-release-only-MOVE', release_only(source, route, extract),
                        f'/{route}/direction neutral reentry'))
    mutants.extend([
        ('fallback-old-release-only-MOVE', fallback_release_only(source, extract),
         '/fallback/immediate direction and reentry'),
        ('browser-old-reject-duplicate-owner', browser_reject_duplicate(source, extract),
         '/browser/same-key two-finger ownership and reorder'),
    ])
    with tempfile.TemporaryDirectory(prefix='nokia-dpad-mutants-') as temp:
        folder = Path(temp)
        baseline = execute(folder / 'baseline', test_bytes, snapshot, source)
        if baseline.returncode:
            raise AssertionError('Unmodified baseline must compile and pass before mutation checks:\n' +
                                 baseline.stdout + '\n' + baseline.stderr)
        success = re.search(r'OK: \d+ production Shell contracts; \d+ assertions; 0 failures', baseline.stdout)
        assert success, 'Baseline exited without the Java contract success summary'
        print('BASELINE ' + success[0], flush=True)
        for name, mutant, contract in mutants:
            assert mutant != source, f'{name}: mutation did not change production snapshot'
            result = execute(folder / name, test_bytes, snapshot, mutant)
            require_runtime_failure(name, result, contract)
    print(f'OK: {len(mutants)}/{len(mutants)} old-behavior mutants compiled and failed relevant runtime assertions; '
          'production source and regression test unchanged', flush=True)


if __name__ == '__main__':
    main()
