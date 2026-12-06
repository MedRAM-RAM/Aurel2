// Run with node --test tests/apps-update.test.cjs (no dependencies).
// Keeps every catalog app in app/src/main/assets/apps.json aligned with Aurel's
// declarative update standards in AGENTS.md.
const {test} = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');

const catalog = JSON.parse(fs.readFileSync('app/src/main/assets/apps.json', 'utf8'));
const validKinds = new Set(['apk', 'oci', 'stamp', 'pypi', 'manual']);

test('every catalog app declares a valid update spec', () => {
  for (const app of catalog) {
    assert.ok(app.update && typeof app.update === 'object' && !Array.isArray(app.update), `${app.id} is missing an update spec`);
    assert.ok(validKinds.has(app.update.kind), `${app.id} has unknown update.kind "${app.update.kind}"`);
  }
});

test('apk apps list non-empty packages matching their install script', () => {
  for (const app of catalog.filter(a => a.update.kind === 'apk')) {
    assert.ok(Array.isArray(app.update.packages) && app.update.packages.length > 0, `${app.id} apk packages must be non-empty`);
    for (const pkg of app.update.packages) {
      assert.match(pkg, /^[a-z0-9._+-]+$/, `${app.id} invalid apk package name "${pkg}"`);
    }
    assert.ok(app.install.includes(app.update.packages[0]), `${app.id} install script must install primary package "${app.update.packages[0]}"`);
  }
});

test('oci apps pin immutable image tags (never :latest)', () => {
  for (const app of catalog.filter(a => a.update.kind === 'oci')) {
    const entries = Object.entries(app.images || {});
    assert.ok(entries.length > 0, `${app.id} oci update requires non-empty images`);
    for (const [key, ref] of entries) {
      assert.ok(!ref.endsWith(':latest'), `${app.id} image "${key}" must not use :latest (${ref})`);
      assert.ok(ref.includes(':') || ref.includes('@sha256:'), `${app.id} image "${key}" must pin a version tag or digest (${ref})`);
    }
  }
});

test('pypi apps declare package and venv matching install script', () => {
  for (const app of catalog.filter(a => a.update.kind === 'pypi')) {
    assert.ok(app.update.package && /^[a-zA-Z0-9._-]+$/.test(app.update.package), `${app.id} invalid pypi package`);
    assert.ok(app.update.venv && app.update.venv.startsWith('/'), `${app.id} pypi venv must be an absolute guest path`);
    assert.ok(app.install.includes(app.update.venv), `${app.id} install script must create ${app.update.venv}`);
    assert.ok(app.install.includes(app.update.package), `${app.id} install script must install ${app.update.package}`);
  }
});
