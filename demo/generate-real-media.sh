#!/usr/bin/env bash
set -euo pipefail

out="${1:-/tmp/tessera-real-media}"
mkdir -p "$out"

still_jpg() {
  local name="$1" size="$2"
  rm -f "$out/$name.jpg" "$out/$name-preview.jpg"
  ffmpeg -y -loglevel error -f lavfi -i "testsrc2=size=$size:rate=1:duration=1" \
    -vf "noise=alls=20:allf=t+u" -frames:v 1 -q:v 2 "$out/$name.jpg"
  ffmpeg -y -loglevel error -i "$out/$name.jpg" -frames:v 1 -vf "scale=300:-2" -q:v 6 "$out/$name-preview.jpg"
}

still_png() {
  local name="$1" size="$2"
  rm -f "$out/$name.png" "$out/$name-preview.jpg"
  ffmpeg -y -loglevel error -f lavfi -i "testsrc2=size=$size:rate=1:duration=1" \
    -vf "noise=alls=12:allf=t+u" -frames:v 1 "$out/$name.png"
  ffmpeg -y -loglevel error -i "$out/$name.png" -frames:v 1 -vf "scale=300:-2" -q:v 6 "$out/$name-preview.jpg"
}

video_mp4() {
  local name="$1" size="$2" fps="$3" duration="$4"
  rm -f "$out/$name.mp4" "$out/$name-preview.jpg"
  ffmpeg -y -loglevel error -f lavfi -i "testsrc2=size=$size:rate=$fps:duration=$duration" \
    -f lavfi -i "sine=frequency=440:duration=$duration" \
    -c:v libx264 -profile:v high -pix_fmt yuv420p -crf 24 -preset ultrafast \
    -c:a aac -b:a 96k -movflags +faststart -shortest "$out/$name.mp4"
  ffmpeg -y -loglevel error -i "$out/$name.mp4" -frames:v 1 -vf "scale=300:-2" -q:v 6 "$out/$name-preview.jpg"
}

video_webm() {
  local name="$1" size="$2" fps="$3" duration="$4"
  rm -f "$out/$name.webm" "$out/$name-preview.jpg"
  ffmpeg -y -loglevel error -f lavfi -i "testsrc2=size=$size:rate=$fps:duration=$duration" \
    -f lavfi -i "sine=frequency=523:duration=$duration" \
    -c:v libvpx-vp9 -deadline realtime -cpu-used 8 -row-mt 1 -b:v 3M \
    -c:a libopus -b:a 96k -shortest "$out/$name.webm"
  ffmpeg -y -loglevel error -i "$out/$name.webm" -frames:v 1 -vf "scale=300:-2" -q:v 6 "$out/$name-preview.jpg"
}

still_jpg real-image-12mp-portrait 3000x4000
still_jpg real-image-12mp-landscape 4000x3000
still_png real-image-16mp-portrait 3200x5000
still_jpg real-image-8mp-landscape 3840x2160

rm -f "$out/real-animated.gif" "$out/real-animated-preview.jpg"
ffmpeg -y -loglevel error -f lavfi -i "testsrc2=size=600x600:rate=15:duration=3" \
  -vf "split[a][b];[a]palettegen=max_colors=128[p];[b][p]paletteuse=dither=bayer:bayer_scale=3" "$out/real-animated.gif"
ffmpeg -y -loglevel error -i "$out/real-animated.gif" -frames:v 1 -vf "scale=300:-2" -q:v 6 "$out/real-animated-preview.jpg"

video_mp4 real-video-1080p-30s 1920x1080 30 30
video_webm real-video-1080p-60s 1080x1920 24 60
video_mp4 real-video-4k-45s 3840x2160 24 45
video_mp4 real-video-1080p-120s 1920x1080 24 120
video_mp4 real-video-4k-30s 2160x3840 24 30

ls -lh "$out"
