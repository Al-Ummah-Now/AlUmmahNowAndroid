// node --test scripts/app-release.test.mjs — buildManifest's artifact entries, osSigned in particular (#95)
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { buildManifest } from './app-release.mjs';

const dir = mkdtempSync(join(tmpdir(), 'app-release-test-'));
const apk = join(dir, 'AlUmmahNowStudio-2026.12.7.1.apk');
writeFileSync(apk, 'apk bytes');

const manifest = (artifact) =>
	buildManifest({
		repo: 'AlUmmahNowAndroid',
		tag: 'v2026.12.7.1',
		version: '2026.12.7.1',
		channel: 'stable',
		notesEn: 'Notes',
		notesAr: 'ملاحظات',
		artifacts: [{ app: 'studio', platform: 'android', kind: 'apk', file: apk, ...artifact }],
		publishedAt: '2026-12-07T00:00:00Z',
	});

test('osSigned false (pre-release key) is kept', () => {
	assert.equal(manifest({ osSigned: false }).artifacts[0].osSigned, false);
});

test('osSigned true (upload key) is kept', () => {
	assert.equal(manifest({ osSigned: true }).artifacts[0].osSigned, true);
});

test('osSigned left out stays out', () => {
	const [a] = manifest({}).artifacts;
	assert.equal('osSigned' in a, false);
	assert.deepEqual(Object.keys(a), ['app', 'platform', 'kind', 'url', 'sha256', 'size']);
	assert.equal(a.url, 'https://github.com/Al-Ummah-Now/AlUmmahNowAndroid/releases/download/v2026.12.7.1/AlUmmahNowStudio-2026.12.7.1.apk');
	assert.equal(a.size, 9);
});

test('a non-boolean osSigned is refused', () => {
	for (const osSigned of ['false', 0, 1, null]) assert.throws(() => manifest({ osSigned }), /osSigned must be true or false/);
});
