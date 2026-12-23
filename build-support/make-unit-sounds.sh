#!/usr/bin/env bash
# Generates distinct mono Ogg Vorbis unit weapon shoot and hit/explosion clips
# exclusively from existing clips in assets/ironroost/sounds/ and ffmpeg synthesis.
# Usage: bash build-support/make-unit-sounds.sh
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
SRC="$ROOT/src/main/resources/resourcepack/assets/ironroost/sounds"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

# Two-pass render: synthesize/filter to float WAV, trim any leading silence,
# normalize the peak to about -3 dB, and encode mono 48 kHz Ogg Vorbis (<= 30 KB).
render() {
  local out="$1"
  local dur="$2"
  shift 2
  local raw="$TMP/${out%.ogg}_raw.wav"
  local trimmed="$TMP/${out%.ogg}_trim.wav"

  ffmpeg -y -v error "$@" -t "$dur" -ac 1 -ar 48000 -c:a pcm_f32le "$raw"

  # Remove any leading silence below -38 dB so playback has zero latency
  ffmpeg -y -v error -i "$raw" \
    -af "silenceremove=start_periods=1:start_duration=0:start_threshold=-38dB,afade=t=out:st=$(awk "BEGIN{printf \"%.3f\", ($dur > 0.06 ? $dur - 0.04 : 0.01)}"):d=0.04" \
    -t "$dur" -ac 1 -ar 48000 -c:a pcm_f32le "$trimmed"

  local max_vol
  max_vol="$(ffmpeg -v info -i "$trimmed" -af volumedetect -f null - 2>&1 \
    | awk '/max_volume:/ {print $(NF-1); exit}')"
  if [ -z "$max_vol" ]; then
    echo "$out: nothing left after trimming" >&2
    return 1
  fi
  local gain
  gain="$(awk -v m="$max_vol" 'BEGIN { printf "%.2f", (-3.0 - m) }')"

  ffmpeg -y -v error -i "$trimmed" \
    -af "volume=${gain}dB,alimiter=limit=0.72:attack=1:release=20:level=disabled" \
    -ac 1 -ar 48000 -c:a libvorbis -q:a 2 "$SRC/$out"
}

# ==============================================================================
# 13 Unit Shoot Clips (every weapon has a unique clip)
# ==============================================================================

# 1. rapid: short, hard light-cannon thump (muzzle crack + thump + quick sub drop); it ends before the next shot
render "unit-rapid-shoot.ogg" 0.42 \
  -i "$SRC/thump.ogg" \
  -f lavfi -i "aevalsrc=sin(2*PI*(165*t-150*t*t))*exp(-t*11):d=0.42:s=48000" \
  -f lavfi -i "anoisesrc=d=0.42:c=pink:r=48000:s=611" \
  -filter_complex "[0:a]asetrate=48000*0.98,aresample=48000,lowpass=f=1900,volume=0.9[a]; \
                   [1:a]volume=0.95[b]; \
                   [2:a]lowpass=f=3400,aeval='val(0)*exp(-t*26)':c=same,volume=1.1[c]; \
                   [a][b][c]amix=inputs=3:duration=longest:normalize=0,afade=t=out:st=0.26:d=0.16"

# 2. machine_gun: short, light, rapid-fire autocannon pop (smg + bandpass snap)
render "unit-machine_gun-shoot.ogg" 0.16 \
  -i "$SRC/smg.ogg" \
  -f lavfi -i "anoisesrc=d=0.06:c=white:r=48000:s=102" \
  -filter_complex "[0:a]asetrate=48000*1.28,aresample=48000,highpass=f=320,lowpass=f=6800,afade=t=out:st=0.09:d=0.07[a]; \
                   [1:a]bandpass=f=2400:t=h:w=1200,aeval='val(0)*exp(-t*48)':c=same,volume=0.45[b]; \
                   [a][b]amix=inputs=2:duration=longest:normalize=0"

# 3. siege: heavy deep artillery cannon boom (pitched-down thump + sub drop)
render "unit-siege-shoot.ogg" 0.85 \
  -i "$SRC/thump.ogg" \
  -f lavfi -i "aevalsrc=sin(2*PI*(88*t-26*t*t))*exp(-t*3.8):d=0.85:s=48000" \
  -filter_complex "[0:a]asetrate=48000*0.68,aresample=48000,lowpass=f=950,bass=g=5:f=110[a]; \
                   [1:a]lowpass=f=300,volume=0.85[b]; \
                   [a][b]amix=inputs=2:duration=longest:normalize=0"

# 4. mortar: hollow pneumatic tube thump (pitched-up thump + resonant tube pop)
render "unit-mortar-shoot.ogg" 0.50 \
  -i "$SRC/thump.ogg" \
  -f lavfi -i "aevalsrc=sin(2*PI*(210*t-95*t*t))*exp(-t*7.5):d=0.50:s=48000" \
  -filter_complex "[0:a]asetrate=48000*1.18,aresample=48000,bandpass=f=340:t=h:w=420[a]; \
                   [1:a]volume=0.75[b]; \
                   [a][b]amix=inputs=2:duration=longest:normalize=0"

# 5. rocket: fiery rocket ignition + rushing whoosh (rocket-launcher + jet)
render "unit-rocket-shoot.ogg" 0.75 \
  -i "$SRC/rocket-launcher.ogg" -i "$SRC/jet.ogg" \
  -filter_complex "[0:a]atrim=start=0.02:end=0.77,asetpts=PTS-STARTPTS,lowpass=f=3400,volume=0.9[a]; \
                   [1:a]asetrate=48000*0.92,aresample=48000,bandpass=f=900:t=h:w=1400,volume=0.65[b]; \
                   [a][b]amix=inputs=2:duration=longest:normalize=0,afade=t=out:st=0.55:d=0.20"

# 6. faf_missile: guided missile lock chirp + sharp high thruster hiss
render "unit-faf_missile-shoot.ogg" 0.65 \
  -i "$SRC/jet.ogg" \
  -f lavfi -i "aevalsrc='(lt(t,0.045)*sin(2*PI*1680*t)+gte(t,0.045)*lt(t,0.095)*sin(2*PI*2240*t))*exp(-t*10)':d=0.12:s=48000" \
  -f lavfi -i "anoisesrc=d=0.65:c=pink:r=48000:s=206" \
  -filter_complex "[0:a]asetrate=48000*1.42,aresample=48000,highpass=f=1100,volume=0.75[a]; \
                   [1:a]volume=0.55[b]; \
                   [2:a]highpass=f=2200,aeval='val(0)*exp(-t*4.5)':c=same,volume=0.55[c]; \
                   [a][b][c]amix=inputs=3:duration=longest:normalize=0,afade=t=out:st=0.45:d=0.20"

# 7. flamethrower: roaring flame jet with fast crackle flicker
render "unit-flamethrower-shoot.ogg" 0.50 \
  -i "$SRC/jet.ogg" \
  -f lavfi -i "anoisesrc=d=0.50:c=brown:r=48000:s=307" \
  -filter_complex "[0:a]asetrate=48000*1.15,aresample=48000,bandpass=f=1200:t=h:w=1800,tremolo=f=24:d=0.45[a]; \
                   [1:a]bandpass=f=650:t=h:w=900,aeval='val(0)*exp(-t*3.5)':c=same,volume=0.8[b]; \
                   [a][b]amix=inputs=2:duration=longest:normalize=0,afade=t=out:st=0.35:d=0.15"

# 8. laser: focused sci-fi downward FM zap + crisp beam harmonic
render "unit-laser-shoot.ogg" 0.36 \
  -i "$SRC/beam.ogg" \
  -f lavfi -i "aevalsrc=(sin(2*PI*(2600*t-2900*t*t))+0.4*sin(2*PI*(5200*t-5800*t*t)))*exp(-t*9.5):d=0.36:s=48000" \
  -filter_complex "[0:a]atrim=start=0.03:end=0.39,asetpts=PTS-STARTPTS,asetrate=48000*1.25,aresample=48000,highpass=f=1400,volume=0.55[a]; \
                   [1:a]highpass=f=400,volume=0.95[b]; \
                   [a][b]amix=inputs=2:duration=longest:normalize=0"

# 9. lightning: high-voltage electric arc crack + static snap
render "unit-lightning-shoot.ogg" 0.52 \
  -i "$SRC/dry.ogg" \
  -f lavfi -i "anoisesrc=d=0.52:c=white:r=48000:s=409" \
  -f lavfi -i "aevalsrc=(sin(2*PI*180*t)+0.6*sin(2*PI*540*t)+0.4*sin(2*PI*900*t))*exp(-t*6.5):d=0.52:s=48000" \
  -filter_complex "[0:a]asetrate=48000*1.5,aresample=48000,volume=0.8[a]; \
                   [1:a]highpass=f=1600,aeval='val(0)*(0.35+0.65*abs(sin(2*PI*38*t)))*exp(-t*5.5)':c=same,volume=0.85[b]; \
                   [2:a]bandpass=f=500:t=h:w=700,volume=0.45[c]; \
                   [a][b][c]amix=inputs=3:duration=longest:normalize=0"

# 10. slowness: crystalline frost pulse + icy air shimmer
render "unit-slowness-shoot.ogg" 0.44 \
  -i "$SRC/pulse.ogg" \
  -f lavfi -i "aevalsrc=(sin(2*PI*1950*t)+0.7*sin(2*PI*2930*t)+0.4*sin(2*PI*4120*t))*exp(-t*7.2)*(0.6+0.4*sin(2*PI*28*t)):d=0.44:s=48000" \
  -filter_complex "[0:a]asetrate=48000*0.68,aresample=48000,bandpass=f=800:t=h:w=900,volume=0.65[a]; \
                   [1:a]highpass=f=1500,volume=0.85[b]; \
                   [a][b]amix=inputs=2:duration=longest:normalize=0"

# 11. teleport: phase-warp rising-then-falling resonant swoosh
render "unit-teleport-shoot.ogg" 0.56 \
  -i "$SRC/beam.ogg" \
  -f lavfi -i "aevalsrc=sin(2*PI*(240*t+1400*t*t-1600*t*t*t)+1.8*sin(2*PI*18*t))*exp(-t*3.6):d=0.56:s=48000" \
  -filter_complex "[0:a]atrim=start=0.03:end=0.59,asetpts=PTS-STARTPTS,asetrate=48000*0.62,aresample=48000,bandpass=f=700:t=h:w=1000,volume=0.55[a]; \
                   [1:a]lowpass=f=3200,volume=0.9[b]; \
                   [a][b]amix=inputs=2:duration=longest:normalize=0"

# 12. healing: warm harmonic major-triad restorative chime
render "unit-healing-shoot.ogg" 0.48 \
  -i "$SRC/pulse.ogg" \
  -f lavfi -i "aevalsrc=(sin(2*PI*523.25*t)+0.75*sin(2*PI*659.25*t)+0.65*sin(2*PI*783.99*t)+0.4*sin(2*PI*1046.5*t))*exp(-t*5.5):d=0.48:s=48000" \
  -filter_complex "[0:a]asetrate=48000*1.55,aresample=48000,highpass=f=1800,volume=0.22[a]; \
                   [1:a]lowpass=f=4000,volume=0.95[b]; \
                   [a][b]amix=inputs=2:duration=longest:normalize=0"

# 13. shield_generator: resonant energy barrier hum/deflect
render "unit-shield_generator-shoot.ogg" 0.50 \
  -i "$SRC/beam.ogg" \
  -f lavfi -i "aevalsrc=(sin(2*PI*310*t+0.5*sin(2*PI*14*t))+0.7*sin(2*PI*465*t)+0.45*sin(2*PI*620*t))*exp(-t*4.5):d=0.50:s=48000" \
  -filter_complex "[0:a]atrim=start=0.03:end=0.53,asetpts=PTS-STARTPTS,asetrate=48000*0.85,aresample=48000,bandpass=f=1200:t=h:w=900,volume=0.4[a]; \
                   [1:a]lowpass=f=2200,volume=0.95[b]; \
                   [a][b]amix=inputs=2:duration=longest:normalize=0"

# ==============================================================================
# Unit Hit & Explosion Clips (unit.<weapon>.hit)
# ==============================================================================

# rapid hit (explosion): small, dry shell burst, short enough to follow one another
render "unit-rapid-hit.ogg" 0.60 \
  -i "$SRC/thump.ogg" \
  -f lavfi -i "anoisesrc=d=0.60:c=pink:r=48000:s=612" \
  -f lavfi -i "aevalsrc=sin(2*PI*(125*t-70*t*t))*exp(-t*7):d=0.60:s=48000" \
  -filter_complex "[0:a]asetrate=48000*0.82,aresample=48000,lowpass=f=1200,volume=0.75[a]; \
                   [1:a]lowpass=f=2600,aeval='val(0)*exp(-t*9)':c=same,volume=1.0[b]; \
                   [2:a]lowpass=f=260,volume=0.8[c]; \
                   [a][b][c]amix=inputs=3:duration=longest:normalize=0,afade=t=out:st=0.4:d=0.2"

# laser hit: searing plasma sizzle
render "unit-laser-hit.ogg" 0.24 \
  -f lavfi -i "anoisesrc=d=0.24:c=white:r=48000:s=501" \
  -f lavfi -i "aevalsrc=sin(2*PI*(1700*t-2400*t*t))*exp(-t*13):d=0.24:s=48000" \
  -filter_complex "[0:a]highpass=f=2600,aeval='val(0)*exp(-t*11)':c=same,volume=0.7[a]; \
                   [1:a]volume=0.8[b]; \
                   [a][b]amix=inputs=2:duration=longest:normalize=0"

# healing hit: bright crystalline heal sparkle
render "unit-healing-hit.ogg" 0.34 \
  -f lavfi -i "aevalsrc=(sin(2*PI*880*t)+0.8*sin(2*PI*1108.73*t)+0.7*sin(2*PI*1318.51*t)+0.5*sin(2*PI*1760*t))*exp(-t*8.5):d=0.34:s=48000" \
  -filter_complex "[0:a]highpass=f=500"

# slowness hit: crisp frost crystal shatter
render "unit-slowness-hit.ogg" 0.32 \
  -f lavfi -i "anoisesrc=d=0.32:c=white:r=48000:s=504" \
  -f lavfi -i "aevalsrc=(sin(2*PI*2450*t)+0.8*sin(2*PI*3420*t)+0.6*sin(2*PI*4810*t))*exp(-t*14):d=0.32:s=48000" \
  -filter_complex "[0:a]highpass=f=3200,aeval='val(0)*exp(-t*12)':c=same,volume=0.65[a]; \
                   [1:a]highpass=f=2000,volume=0.85[b]; \
                   [a][b]amix=inputs=2:duration=longest:normalize=0"

# siege hit (explosion): massive deep artillery detonation
render "unit-siege-hit.ogg" 1.25 \
  -i "$SRC/thump.ogg" \
  -f lavfi -i "anoisesrc=d=1.25:c=brown:r=48000:s=601" \
  -f lavfi -i "aevalsrc=sin(2*PI*(72*t-20*t*t))*exp(-t*2.6):d=1.25:s=48000" \
  -filter_complex "[0:a]asetrate=48000*0.55,aresample=48000,lowpass=f=650,volume=0.9[a]; \
                   [1:a]lowpass=f=750,aeval='val(0)*exp(-t*2.4)':c=same,volume=0.95[b]; \
                   [2:a]lowpass=f=180,volume=0.85[c]; \
                   [a][b][c]amix=inputs=3:duration=longest:normalize=0"

# mortar hit (explosion): punchy high-explosive shell blast with debris
render "unit-mortar-hit.ogg" 1.05 \
  -i "$SRC/thump.ogg" \
  -f lavfi -i "anoisesrc=d=1.05:c=pink:r=48000:s=602" \
  -f lavfi -i "aevalsrc=sin(2*PI*(112*t-38*t*t))*exp(-t*3.4):d=1.05:s=48000" \
  -filter_complex "[0:a]asetrate=48000*0.84,aresample=48000,lowpass=f=1600,volume=0.8[a]; \
                   [1:a]bandpass=f=850:t=h:w=1400,aeval='val(0)*exp(-t*3.0)':c=same,volume=0.9[b]; \
                   [2:a]lowpass=f=260,volume=0.75[c]; \
                   [a][b][c]amix=inputs=3:duration=longest:normalize=0"

# rocket hit (explosion): sharp concussive warhead blast
render "unit-rocket-hit.ogg" 0.95 \
  -i "$SRC/shotgun.ogg" \
  -f lavfi -i "anoisesrc=d=0.95:c=pink:r=48000:s=603" \
  -f lavfi -i "aevalsrc=sin(2*PI*(145*t-52*t*t))*exp(-t*3.8):d=0.95:s=48000" \
  -filter_complex "[0:a]asetrate=48000*0.76,aresample=48000,lowpass=f=2400,volume=0.8[a]; \
                   [1:a]lowpass=f=2200,aeval='val(0)*exp(-t*3.4)':c=same,volume=0.85[b]; \
                   [2:a]lowpass=f=320,volume=0.75[c]; \
                   [a][b][c]amix=inputs=3:duration=longest:normalize=0"

# faf_missile hit (explosion): high-energy guided missile detonation with bright crack
render "unit-faf_missile-hit.ogg" 0.98 \
  -i "$SRC/sniper.ogg" \
  -f lavfi -i "anoisesrc=d=0.98:c=white:r=48000:s=604" \
  -f lavfi -i "aevalsrc=sin(2*PI*(130*t-46*t*t))*exp(-t*3.6):d=0.98:s=48000" \
  -filter_complex "[0:a]atrim=start=0:end=0.65,asetpts=PTS-STARTPTS,asetrate=48000*0.72,aresample=48000,lowpass=f=3200,volume=0.75[a]; \
                   [1:a]bandpass=f=1800:t=h:w=2600,aeval='val(0)*exp(-t*4.0)':c=same,volume=0.75[b]; \
                   [2:a]lowpass=f=280,volume=0.8[c]; \
                   [a][b][c]amix=inputs=3:duration=longest:normalize=0"

# lightning hit (explosion): thunderous electric blast
render "unit-lightning-hit.ogg" 0.80 \
  -f lavfi -i "anoisesrc=d=0.80:c=white:r=48000:s=605" \
  -f lavfi -i "aevalsrc=(sin(2*PI*(95*t-30*t*t))+0.45*sin(2*PI*240*t))*exp(-t*4.0):d=0.80:s=48000" \
  -filter_complex "[0:a]bandpass=f=2100:t=h:w=3200,aeval='val(0)*(0.4+0.6*abs(sin(2*PI*29*t)))*exp(-t*4.2)':c=same,volume=0.85[a]; \
                   [1:a]lowpass=f=600,volume=0.8[b]; \
                   [a][b]amix=inputs=2:duration=longest:normalize=0"

echo "Generated all 22 unit sound clips in $SRC"
