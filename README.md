# react-native-music-metadata

Android-only React Native TurboModule for reading and writing local music metadata with TagLib 2.3.2, including range-based remote metadata reading.

## Installation


```sh
npm install react-native-music-metadata
```


## Usage


```ts
import {
	readMetadata,
	readMetadataFull,
	readMetadataBuffer,
	readMetadataFullUrl,
	readMetadataUrl,
	readPic,
	readLyric,
	writeMetadata,
} from 'react-native-music-metadata';

const metadata = await readMetadata('/storage/emulated/0/Music/track.flac');
const fullMetadata = await readMetadataFull('content://...');
const fromBuffer = await readMetadataBuffer(base64AudioFile);
const remoteMetadata = await readMetadataUrl('https://example.com/track.m4a', {
	headers: { Authorization: 'Bearer token' },
});
const remoteFullMetadata = await readMetadataFullUrl('https://example.com/track.m4a');
const cover = await readPic('/storage/emulated/0/Music/track.mp3'); // { format, data, type? } | null
const lyrics = await readLyric('/storage/emulated/0/Music/track.mp3');

await writeMetadata('/storage/emulated/0/Music/track.mp3', {
	title: 'Updated title',
	artists: ['Artist'],
	lyrics: '[00:00.00]Lyrics',
});
```

File access is subject to Android storage permissions or the URI grant provided by the caller. The host app must declare the `INTERNET` permission for remote reads, and cleartext HTTP requests are subject to the app's network security configuration.

`readMetadataUrl` and `readMetadataFullUrl` read `http://` and `https://` URLs with HTTP range requests, so only the parts of the file TagLib needs are fetched (for example a `moov` atom at the end of an M4A or a large embedded cover). Responses are cached in memory in 32 KiB chunks up to 8 MiB per call. If the server ignores `Range` requests, does not report the file size, or returns an unsatisfiable range without a size, the call rejects by default. Set `fallbackToFullDownload: true` to allow one bounded full download (up to 512 MiB) and parse the staged file instead. The default per-request connect/read timeout is 15 seconds and the default total fetch budget is 64 MiB; override them with `timeoutMs` and `maxFetchBytes` (up to 512 MiB). Pass authentication or cookie headers with `headers`; hop-by-hop/entity headers, duplicate header names (case-insensitive), invalid header characters and overly long headers/URLs are rejected. A URL with `user:password@` is converted to a Basic authorization header. Sensitive headers are not forwarded to a different redirect origin. Only `identity` content encoding is supported for range reads; a gzip full-download fallback is decoded when possible. `skipCovers` only skips decoding and returning pictures; TagLib may still fetch a complete tag block to parse it. Remote metadata is read-only.

Buffer APIs expect base64 for a complete audio file, not an arbitrary partial byte range.

Writes run one at a time with up to 50 pending operations. Queue overflow rejects with `E_WRITE_QUEUE_FULL`. Local audio files are limited to 512 MiB; base64 audio buffers are limited to 128 MiB. Embedded pictures are limited to eight images of at most 32 MiB each.

Lyrics are plain text. `MusicMetadataFull.lyrics` is an array of text values returned by TagLib; synchronized ID3 lyrics are not normalized. `rawTags` contains TagLib's parsed textual properties as arrays of strings. Binary frames that TagLib cannot map to text are omitted; cover art is returned separately as `Picture` objects with MIME type `format`, base64 `data`, and optional image `type`. `readPic` returns `null` when no cover is found. `bitsPerSample` is omitted because TagLib's generic audio-properties API does not provide it reliably across formats.

Neighboring `.jpg`, `.jpeg`, `.png`, or `.lrc` files are checked only for absolute filesystem paths. SAF document URIs do not provide a portable way to enumerate sibling documents, so those calls use embedded metadata only.

Only Android is supported. Calls reject on other platforms.

## Contributing

- [Development workflow](CONTRIBUTING.md#development-workflow)
- [Sending a pull request](CONTRIBUTING.md#sending-a-pull-request)
- [Code of conduct](CODE_OF_CONDUCT.md)

## License

MIT

---

Made with [create-react-native-library](https://github.com/callstack/react-native-builder-bob)
