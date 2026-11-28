const { spawn } = require('child_process');
const path = require('path');

process.env.NEXT_TELEMETRY_DISABLED = '1';

const patchPath = path.resolve(__dirname, 'patch-exfat.js').replace(/\\/g, '/');
const current = process.env.NODE_OPTIONS || '';
if (!current.includes('patch-exfat.js')) {
  process.env.NODE_OPTIONS = `${current} --require "${patchPath}"`.trim();
}

const args = process.argv.slice(2);
const nextBin = path.resolve(__dirname, 'node_modules/next/dist/bin/next');

const child = spawn(process.execPath, [nextBin, ...args], {
  stdio: ['ignore', 'pipe', 'pipe'],
  shell: false,
});

child.stdout.on('data', (d) => {
  process.stdout.write(d);
});

child.stderr.on('data', (d) => {
  process.stderr.write(d);
});

child.on('error', (err) => {
  console.error('[run-next] child error:', err);
});

child.on('exit', (code, signal) => {
  if (code === 0) {
    console.log(`[run-next] child completed successfully (code 0)`);
  } else {
    console.error(`[run-next] child exited with code: ${code}, signal: ${signal}`);
  }
  process.exit(code ?? 0);
});

process.on('uncaughtException', (err) => {
  console.error('[run-next] uncaughtException:', err);
});

process.on('unhandledRejection', (err) => {
  console.error('[run-next] unhandledRejection:', err);
});

process.on('SIGINT', () => child.kill('SIGINT'));
process.on('SIGTERM', () => child.kill('SIGTERM'));
