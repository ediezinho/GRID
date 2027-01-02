#!/usr/bin/env bash
# Monta o Reel: social/reel.sh PASTA, com reel.mkv dentro (SiteMediaTest.reel, -Dgrid.site=PASTA). Sai PASTA/out/2-reel.mp4, sem som.
set -euo pipefail
d=$1; here=$(cd "$(dirname "$0")" && pwd); mkdir -p "$d/r" "$d/out"; node "$here/render.js" 2027-01-reel "$d/r"
t() { echo "format=rgba,fade=in:st=$1:d=0.25:alpha=1,fade=out:st=$2:d=0.2:alpha=1"; }
img() { for f in "$@"; do printf -- '-loop 1 -framerate 30 -t 17.4 -i %s ' "$d/r/$f.png"; done; }
# shellcheck disable=SC2046
ffmpeg -loglevel error -y -i "$d/reel.mkv" $(img fundo masc aro t1 t2 t3 t4 fim) -filter_complex "
[0:v]trim=0:14.6,setpts=PTS-STARTPTS,fps=30,scale=704:1526:flags=lanczos,format=rgba[app];[2:v]format=rgba,alphaextract[m];[app][m]alphamerge=shortest=1[cel];
[1:v]format=rgba[b];[b][cel]overlay=188:538:eof_action=repeat[x0];[x0][3:v]overlay[x1];
[4:v]format=rgba,fade=out:st=2.7:d=0.2:alpha=1[a];[5:v]$(t 2.9 7.3)[b2];[6:v]$(t 7.5 11.7)[c];[7:v]$(t 11.9 14.4)[e];[8:v]format=rgba,fade=in:st=14.2:d=0.3:alpha=1[f];
[x1][a]overlay[y1];[y1][b2]overlay[y2];[y2][c]overlay[y3];[y3][e]overlay[y4];[y4][f]overlay,scale=out_color_matrix=bt709,format=yuv420p[v]" \
  -map "[v]" -t 17.4 -r 30 -c:v libx264 -preset medium -crf 17 -profile:v high -colorspace bt709 -color_primaries bt709 -color_trc bt709 -movflags +faststart "$d/out/2-reel.mp4"
cp "$d/r/capa.png" "$d/out/2-reel-capa.png"
