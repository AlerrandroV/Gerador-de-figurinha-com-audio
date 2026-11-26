import assert from 'node:assert/strict'
import { execFileSync } from 'node:child_process'
import { test } from 'node:test'
import { addExif, isAnimatedWebp } from '../src/exif.js'
import { imageToWebp, probe, toOpus, videoToWebp, withTmp } from '../src/media.js'

const ff = (...args) => execFileSync('ffmpeg', ['-hide_banner', '-loglevel', 'error', '-y', ...args])

test('foto -> webp estático 512x512', () => withTmp(async dir => {
  ff('-f', 'lavfi', '-i', 'testsrc=size=800x450', '-frames:v', '1', `${dir}/in.jpg`)
  const webp = await imageToWebp(`${dir}/in.jpg`, dir)
  assert.equal(webp.subarray(0, 4).toString(), 'RIFF')
  assert.equal(await isAnimatedWebp(webp), false)
  assert.ok(webp.length < 100 * 1024)
}))

test('vídeo com som -> webp animado + opus do próprio vídeo', () => withTmp(async dir => {
  ff('-f', 'lavfi', '-i', 'testsrc2=size=1280x720:rate=30', '-f', 'lavfi', '-i', 'sine=frequency=440',
    '-t', '14', '-c:v', 'libx264', '-pix_fmt', 'yuv420p', '-c:a', 'aac', '-shortest', `${dir}/in.mp4`)
  const info = await probe(`${dir}/in.mp4`)
  assert.equal(info.hasAudio, true)

  const webp = await videoToWebp(`${dir}/in.mp4`, dir)
  assert.equal(await isAnimatedWebp(webp), true)
  assert.ok(webp.length <= 500 * 1024, `webp com ${webp.length} bytes`)

  const audio = await toOpus(`${dir}/in.mp4`, dir)
  assert.equal(audio.buffer.subarray(0, 4).toString(), 'OggS')
  assert.equal(audio.seconds, 10) // cortado no limite
  assert.equal(audio.waveform.length, 64)

  const withExif = await addExif(webp)
  assert.ok(withExif.includes(Buffer.from('sticker-pack-name')))
  assert.equal(await isAnimatedWebp(withExif), true)
}))

test('áudio externo (mp3) curto -> opus', () => withTmp(async dir => {
  ff('-f', 'lavfi', '-i', 'sine=frequency=880:duration=3', `${dir}/a.mp3`)
  const audio = await toOpus(`${dir}/a.mp3`, dir)
  assert.equal(audio.seconds, 3)
}))

test('vídeo sem som é detectado', () => withTmp(async dir => {
  ff('-f', 'lavfi', '-i', 'testsrc=size=320x240:rate=10', '-t', '2', '-pix_fmt', 'yuv420p', `${dir}/v.mp4`)
  assert.equal((await probe(`${dir}/v.mp4`)).hasAudio, false)
  await assert.rejects(toOpus(`${dir}/v.mp4`, dir), /não tem áudio/)
}))
