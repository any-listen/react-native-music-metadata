export interface MusicMetadataBase {
  title: string;
  artists: string[];
  album: string;
  date?: string;
  year?: number;
  releaseDate?: string;
  trackNumber?: number;
  discNumber?: number;
}

export interface Picture {
  format: string;
  data: string;
  type?: string;
}

export interface ReadMetadataOptions {
  skipCovers?: boolean;
}

export interface RemoteReadOptions extends ReadMetadataOptions {
  /**
   * Optional MIME type hint, for example audio/mpeg or audio/flac.
   * Used when the URL and HTTP response do not identify the audio format.
   */
  mimeType?: string;
  /** Additional HTTP request headers such as Authorization or Cookie. */
  headers?: Record<string, string>;
  /** Connect and read timeout for each HTTP request in milliseconds. Defaults to 15000. */
  timeoutMs?: number;
  /** Maximum number of bytes fetched over the network for one call. Defaults to 64 MiB. */
  maxFetchBytes?: number;
  /**
   * Fall back to a bounded full-file download when the server does not support
   * HTTP range requests or does not report the file size. Defaults to false.
   */
  fallbackToFullDownload?: boolean;
}

export interface MusicMetadataCommon extends MusicMetadataBase {
  type: string;
  size: number;
  ext: string;
  lossless?: number;
  bitrate?: number;
  bitsPerSample?: number;
  duration?: number;
  picture?: Picture[];
}

export interface MusicMetadataWrite extends Partial<MusicMetadataCommon> {
  lyrics?: string;
  picture?: Picture[];
}

export interface MusicMetadataFull extends MusicMetadataCommon {
  lyrics?: string[];
  rawTags: Record<string, unknown>;
}
