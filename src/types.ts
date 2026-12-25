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
