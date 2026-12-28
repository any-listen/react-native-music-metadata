import MusicMetadata from './NativeMusicMetadata';
import type {
  MusicMetadataCommon,
  MusicMetadataFull,
  MusicMetadataWrite,
  Picture,
  ReadMetadataOptions,
  RemoteReadOptions,
} from './types';

const DEFAULT_REMOTE_TIMEOUT_MS = 15_000;
const DEFAULT_REMOTE_MAX_FETCH_BYTES = 64 * 1024 * 1024;

export async function readMetadata(
  filePath: string,
  options?: ReadMetadataOptions
): Promise<MusicMetadataCommon | null> {
  return parseResult<MusicMetadataCommon>(
    await MusicMetadata.readMetadata(
      filePath,
      false,
      options?.skipCovers ?? false
    )
  );
}

export async function readMetadataBuffer(
  base64Buffer: string,
  mimeType?: string,
  options?: ReadMetadataOptions
): Promise<MusicMetadataCommon | null> {
  return parseResult<MusicMetadataCommon>(
    await MusicMetadata.readMetadataBuffer(
      base64Buffer,
      false,
      mimeType ?? null,
      options?.skipCovers ?? false
    )
  );
}

export async function readMetadataFull(
  filePath: string,
  options?: ReadMetadataOptions
): Promise<MusicMetadataFull | null> {
  return parseResult<MusicMetadataFull>(
    await MusicMetadata.readMetadata(
      filePath,
      true,
      options?.skipCovers ?? false
    )
  );
}

export async function readMetadataFullBuffer(
  base64Buffer: string,
  mimeType?: string,
  options?: ReadMetadataOptions
): Promise<MusicMetadataFull | null> {
  return parseResult<MusicMetadataFull>(
    await MusicMetadata.readMetadataBuffer(
      base64Buffer,
      true,
      mimeType ?? null,
      options?.skipCovers ?? false
    )
  );
}

export async function readMetadataUrl(
  url: string,
  options?: RemoteReadOptions
): Promise<MusicMetadataCommon | null> {
  return parseResult<MusicMetadataCommon>(
    await MusicMetadata.readMetadataUrl(
      url,
      false,
      serializeRemoteOptions(options)
    )
  );
}

export async function readMetadataFullUrl(
  url: string,
  options?: RemoteReadOptions
): Promise<MusicMetadataFull | null> {
  return parseResult<MusicMetadataFull>(
    await MusicMetadata.readMetadataUrl(
      url,
      true,
      serializeRemoteOptions(options)
    )
  );
}

export async function readPic(
  filePath: string,
  isReadFile = true
): Promise<Picture | null> {
  return parseResult<Picture>(
    await MusicMetadata.readPic(filePath, isReadFile)
  );
}

export function readLyric(
  filePath: string,
  isReadFile = true
): Promise<string> {
  return MusicMetadata.readLyric(filePath, isReadFile);
}

export function writeMetadata(
  filePath: string,
  metadata: MusicMetadataWrite,
  isOverwrite = false
): Promise<void> {
  return MusicMetadata.writeMetadata(filePath, metadata, isOverwrite);
}

function parseResult<T>(json: string | null): T | null {
  return json === null ? null : (JSON.parse(json) as T);
}

function serializeRemoteOptions(options?: RemoteReadOptions): string {
  return JSON.stringify({
    skipCovers: options?.skipCovers ?? false,
    mimeType: options?.mimeType,
    headers: options?.headers,
    timeoutMs: options?.timeoutMs ?? DEFAULT_REMOTE_TIMEOUT_MS,
    maxFetchBytes: options?.maxFetchBytes ?? DEFAULT_REMOTE_MAX_FETCH_BYTES,
    fallbackToFullDownload: options?.fallbackToFullDownload ?? false,
  });
}
