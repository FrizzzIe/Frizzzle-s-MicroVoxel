"""Build and exercise exact Minecraft/loader profiles, retaining logs and artifact hashes."""
from pathlib import Path
import argparse, hashlib, json, os, shutil, signal, subprocess, time

ROOT = Path(__file__).resolve().parents[1]
GRADLE = str(ROOT / ('gradlew.bat' if os.name == 'nt' else 'gradlew'))

def source_digest():
    projects = ['core', 'api', 'common', 'fabric', 'neoforge', 'forge']
    files = [p for project in projects for p in (ROOT / project / 'src').rglob('*') if p.is_file()]
    files += [ROOT / project / 'build.gradle' for project in projects]
    files += [p for folder in ['ports', 'gradle'] for p in (ROOT / folder).rglob('*')
              if p.is_file() and not any(x in p.relative_to(ROOT / folder).parts for x in ['build', '.gradle'])]
    files += [ROOT / name for name in ['build.gradle', 'settings.gradle', 'gradle.properties', 'gradlew', 'gradlew.bat', 'tools/build-versions.py']]
    digest = hashlib.sha256()
    for path in sorted(files):
        digest.update(path.relative_to(ROOT).as_posix().encode())
        digest.update(path.read_bytes())
    return digest.hexdigest()

def run(command, log, timeout):
    started = time.monotonic()
    with log.open('w', encoding='utf-8') as output:
        process = subprocess.Popen(command, cwd=ROOT, env=os.environ, stdout=output, stderr=subprocess.STDOUT, start_new_session=os.name != 'nt')
        try:
            code = process.wait(timeout=timeout)
        except subprocess.TimeoutExpired:
            if os.name == 'nt':
                subprocess.run(['taskkill', '/PID', str(process.pid), '/T', '/F'], capture_output=True)
            else:
                os.killpg(process.pid, signal.SIGKILL)
            code = -1
    return code, round(time.monotonic() - started, 1)

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--versions', nargs='+')
    parser.add_argument('--loaders', nargs='+', choices=['fabric', 'neoforge', 'forge'], default=None)
    parser.add_argument('--smoke', action='store_true', help='Start a dedicated server twice and check terrain survives reload')
    parser.add_argument('--client', action='store_true', help='Enter a prepared smoke world and validate client rendering')
    parser.add_argument('--skip-build', action='store_true')
    parser.add_argument('--offline', action='store_true')
    parser.add_argument('--timeout', type=int, default=1200)
    args = parser.parse_args()
    profiles = json.loads((ROOT / 'gradle/minecraft-versions.json').read_text(encoding='utf-8'))
    properties = dict(line.split('=', 1) for line in (ROOT / 'gradle.properties').read_text(encoding='utf-8').splitlines()
                      if '=' in line and not line.lstrip().startswith('#'))
    versions = args.versions or list(profiles)
    for version in versions:
        if version not in profiles:
            parser.error('Unknown Minecraft target: ' + version)
    output = ROOT / 'build/multiversion'
    output.mkdir(parents=True, exist_ok=True)
    result_file = output / 'matrix-results.json'
    previous = json.loads(result_file.read_text(encoding='utf-8')) if result_file.exists() else []
    records = []
    for version in versions:
        version_loaders = args.loaders or (['fabric', 'forge'] if version == '1.20.1' else ['fabric', 'neoforge'])
        for loader in version_loaders:
            fingerprint = source_digest()
            record = {'minecraft': version, 'loader': loader, 'source_sha256': fingerprint, 'checks': []}
            records.append(record)
            # Automated checks do not need Loom's optional IDE dependency source downloads.
            options = [f'-Pminecraft_version={version}', '-PmicrovoxelSmoke', '-Dfabric.loom.ci=true', '--console=plain']
            if args.offline:
                options.append('--offline')
            if not args.skip_build:
                log = output / f'matrix-build-{version}-{loader}.log'
                code, seconds = run([GRADLE, f':{loader}:build', *options], log, args.timeout)
                artifacts = []
                if code == 0:
                    libs = ROOT / loader / ('build' if version == '1.21.1' else f'build/versions/{version}') / 'libs'
                    artifact = libs / f"{properties['archives_base_name']}-{loader}-{version}-{properties['mod_version']}.jar"
                    if artifact.is_file():
                        artifacts.append(artifact)
                    record['artifacts'] = [{'path': str(p.relative_to(ROOT)), 'sha256': hashlib.sha256(p.read_bytes()).hexdigest()} for p in artifacts]
                record['checks'].append({'check': 'build', 'passed': code == 0 and len(artifacts) == 1, 'seconds': seconds, 'log': str(log.relative_to(ROOT))})
            if args.smoke and all(c['passed'] for c in record['checks']):
                folder = ROOT / loader / f'build/run-smoke-{version}-server'
                folder.mkdir(parents=True, exist_ok=True)
                (folder / 'eula.txt').write_text('eula=true\n', encoding='utf-8')
                (folder / 'server.properties').write_text('online-mode=false\nserver-ip=127.0.0.1\nserver-port=0\nview-distance=2\nsimulation-distance=2\nlevel-seed=724991\nmax-tick-time=120000\n', encoding='utf-8')
                for phase in ['write', 'reload']:
                    log = output / f'matrix-{phase}-{version}-{loader}.log'
                    code, seconds = run([GRADLE, f':{loader}:runServer', *options, f'-PmicrovoxelSmokePhase={phase}'], log, args.timeout)
                    text = log.read_text(encoding='utf-8', errors='replace')
                    passed = code == 0 and 'MICROVOXEL_SMOKE_PASS' in text and 'MICROVOXEL_SMOKE_FAIL' not in text
                    passed &= f'MICROVOXEL_SMOKE_PASS phase={phase}' in text
                    record['checks'].append({'check': phase, 'passed': bool(passed), 'seconds': seconds, 'log': str(log.relative_to(ROOT))})
                    if not passed:
                        break
            if args.client and all(c['passed'] for c in record['checks']):
                source = ROOT / loader / f'build/run-smoke-{version}-server/world'
                target = ROOT / loader / f'build/run-smoke-{version}-client/saves/smoke'
                if not (source / 'level.dat').exists():
                    parser.error('Run --smoke first to create the client fixture world')
                shutil.copytree(source, target, dirs_exist_ok=True, ignore=shutil.ignore_patterns('session.lock'))
                (target.parents[1] / 'options.txt').write_text('onboardAccessibility:false\npauseOnLostFocus:false\nrenderDistance:4\nsimulationDistance:5\n', encoding='utf-8')
                log = output / f'matrix-client-{version}-{loader}.log'
                code, seconds = run([GRADLE, f':{loader}:runClient', *options], log, args.timeout)
                text = log.read_text(encoding='utf-8', errors='replace')
                passed = code == 0 and 'MICROVOXEL_CLIENT_SMOKE_PASS' in text and 'MICROVOXEL_CLIENT_SMOKE_FAIL' not in text
                record['checks'].append({'check': 'client', 'passed': passed, 'seconds': seconds, 'log': str(log.relative_to(ROOT))})
            record['source_unchanged'] = source_digest() == fingerprint
            record['passed'] = all(c['passed'] for c in record['checks']) and bool(record['checks']) and record['source_unchanged']
            print(f"{version} {loader}: {'PASS' if record['passed'] else 'FAIL'}", flush=True)
            merged = {(r['minecraft'], r['loader']): r for r in previous}
            for current in records:
                key = current['minecraft'], current['loader']
                old = merged.get(key, {})
                if old.get('source_sha256') != current['source_sha256']:
                    old = {}
                checks = {c['check']: c for c in old.get('checks', [])}
                checks.update({c['check']: c for c in current['checks']})
                merged[key] = {**old, **current, 'checks': list(checks.values())}
                merged[key]['passed'] = all(c['passed'] for c in checks.values()) and current['source_unchanged']
            result_file.write_text(json.dumps(list(merged.values()), indent=2) + '\n', encoding='utf-8')
    return 0 if all(r['passed'] for r in records) else 1

if __name__ == '__main__':
    raise SystemExit(main())
