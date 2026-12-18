Streamora FFmpeg audio decoder notice

Streamora includes io.put:media3-ffmpeg-decoder:1.11.1+2, which bundles
FFmpeg libraries (libavcodec, libavutil and libswresample) linked into
libffmpegJNI.so. The Media3 Java/JNI wrapper is Apache License 2.0.
FFmpeg is Copyright (c) 2000-2026 the FFmpeg developers and is licensed
under the GNU Lesser General Public License, version 2.1 or later.
FFmpeg was built without --enable-gpl, --enable-nonfree and
--enable-version3.

The full notices shipped with Streamora are in this licenses folder:
- NOTICE-media3-ffmpeg-decoder.txt
- LICENSE-media3-ffmpeg-decoder.txt
- COPYING.LGPLv2.1.txt
- FFMPEG-LICENSE.md

Corresponding source for the exact shipped version (FFmpeg tree, patch,
JNI wrapper, build scripts and BUILD.txt relink commands):
https://repo1.maven.org/maven2/io/put/media3-ffmpeg-decoder/1.11.1+2/media3-ffmpeg-decoder-1.11.1+2-ffmpeg-source.tar.xz

The same archive is mirrored next to the Streamora APK release.

You may replace libffmpegJNI.so with a version you rebuilt from that
source archive, and reverse-engineer Streamora solely to debug such a
modified library. Android requires a modified APK to be re-signed and
reinstalled.
