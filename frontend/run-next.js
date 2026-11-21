const { spawnSync } = require('child_process');
const path = require('path');

const patchPath = path.resolve(__dirname, 'patch-exfat.js').replace(/\\/g, '/');
const current = process.env.NODE_OPTIONS || '';
if (!current.includes('patch-exfat.js')) {
  process.env.NODE_OPTIONS = `${current} --require "${patchPath}"`.trim();
}

const args = process.argv.slice(2);
const result = spawnSync('npx', ['next', ...args], {
  stdio: 'inherit',
  shell: true,
});
process.exit(result.status ?? 0);
