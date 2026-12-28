import type {
  MusicMetadataCommon,
  MusicMetadataFull,
  MusicMetadataWrite,
  Picture,
  ReadMetadataOptions,
  RemoteReadOptions,
} from './types';

export function readMetadata(
  _filePath: string,
  _options?: ReadMetadataOptions
): Promise<MusicMetadataCommon | null> {
  return unsupported<MusicMetadataCommon | null>('readMetadata');
}

export function readMetadataBuffer(
  _base64Buffer: string,
  _mimeType?: string,
  _options?: ReadMetadataOptions
): Promise<MusicMetadataCommon | null> {
  return unsupported<MusicMetadataCommon | null>('readMetadataBuffer');
}

export function readMetadataFull(
  _filePath: string,
  _options?: ReadMetadataOptions
): Promise<MusicMetadataFull | null> {
  return unsupported<MusicMetadataFull | null>('readMetadataFull');
}

export function readMetadataFullBuffer(
  _base64Buffer: string,
  _mimeType?: string,
  _options?: ReadMetadataOptions
): Promise<MusicMetadataFull | null> {
  return unsupported<MusicMetadataFull | null>('readMetadataFullBuffer');
}

export function readMetadataUrl(
  _url: string,
  _options?: RemoteReadOptions
): Promise<MusicMetadataCommon | null> {
  return unsupported<MusicMetadataCommon | null>('readMetadataUrl');
}

export function readMetadataFullUrl(
  _url: string,
  _options?: RemoteReadOptions
): Promise<MusicMetadataFull | null> {
  return unsupported<MusicMetadataFull | null>('readMetadataFullUrl');
}

export function readPic(
  _filePath: string,
  _isReadFile = true
): Promise<Picture | null> {
  return unsupported<Picture | null>('readPic');
}

export function readLyric(
  _filePath: string,
  _isReadFile = true
): Promise<string> {
  return unsupported<string>('readLyric');
}

export function writeMetadata(
  _filePath: string,
  _metadata: MusicMetadataWrite,
  _isOverwrite = false
): Promise<void> {
  return unsupported<void>('writeMetadata');
}

function unsupported<T>(method: string): Promise<T> {
  return Promise.reject(
    new Error(`react-native-music-metadata: ${method} is Android-only.`)
  );
}
