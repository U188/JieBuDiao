import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const pluginId = 'com.iduanju.sports.kq88';
const sourceDir = path.join(root, 'STV', 'Resources', 'Plugins', 'sources', pluginId);
const sourcePath = path.join(sourceDir, 'main.js');
const manifestPath = path.join(sourceDir, 'manifest.json');
const bundlePath = path.join(root, 'STV', 'Resources', 'Plugins', `${pluginId}-1.0.7.idjplugin`);

function readJson(file) {
  return JSON.parse(fs.readFileSync(file, 'utf8'));
}

function extractLegacyBundle() {
  if (fs.existsSync(sourcePath) && fs.existsSync(manifestPath)) return;
  const bundle = readJson(bundlePath);
  fs.mkdirSync(sourceDir, { recursive: true });
  if (!fs.existsSync(sourcePath)) fs.writeFileSync(sourcePath, bundle.files['main.js']);
  if (!fs.existsSync(manifestPath)) fs.writeFileSync(manifestPath, `${JSON.stringify(bundle.manifest, null, 2)}\n`);
}

function build() {
  extractLegacyBundle();
  const manifest = readJson(manifestPath);
  const source = fs.readFileSync(sourcePath, 'utf8');
  const digest = crypto.createHash('sha256').update(source, 'utf8').digest('base64');
  manifest.integrity = { files: { 'main.js': `sha256-${digest}` } };
  const bundle = { manifest, files: { 'main.js': source } };
  fs.writeFileSync(bundlePath, JSON.stringify(bundle));
  return bundle;
}

const bundle = build();
if (process.argv.includes('--check')) {
  const onDisk = readJson(bundlePath);
  const expected = JSON.stringify(bundle);
  if (JSON.stringify(onDisk) !== expected) {
    console.error(`bundle mismatch: ${bundlePath}`);
    process.exitCode = 1;
  }
}

console.log(`built ${bundlePath}`);
console.log(`main.js ${bundle.manifest.integrity.files['main.js']}`);
