import { useState } from 'react';
import {
  ActivityIndicator,
  Pressable,
  ScrollView,
  StyleSheet,
  Text,
  View,
} from 'react-native';
import RNFS from 'react-native-fs';
import {
  readLyric,
  readMetadataFull,
  readMetadataFullBuffer,
  readPic,
  writeMetadata,
} from '../../src';

const samples = [
  {
    label: 'Read MP3 sample',
    path: '/data/user/0/musicmetadata.example/cache/taglib-samples/sample.mp3',
  },
  {
    label: 'Read FLAC sample',
    path: '/data/user/0/musicmetadata.example/cache/taglib-samples/sample.flac',
  },
];

const tests = [
  { key: 'metadata', label: 'Read metadata' },
  { key: 'head', label: 'Read header 128 KiB buffer' },
  { key: 'tail', label: 'Read tail 256 KiB buffer' },
  { key: 'picture', label: 'Read embedded picture' },
  { key: 'lyric', label: 'Read embedded lyrics' },
  { key: 'write', label: 'Write and verify tags' },
] as const;

type TestKey = (typeof tests)[number]['key'];

function previewText(value: string) {
  const characters = Array.from(value);
  if (characters.length <= 50) return value;
  return `${characters.slice(0, 50).join('')}…（剩余 ${characters.length - 50} 个字符）`;
}

export default function App() {
  const [results, setResults] = useState<Record<string, string>>({});
  const [loading, setLoading] = useState<string | null>(null);

  async function runTest(path: string, test: TestKey) {
    const resultKey = `${path}:${test}`;
    setLoading(resultKey);
    try {
      let output: string;
      if (test === 'metadata' || test === 'head' || test === 'tail') {
        let metadata;
        if (test === 'metadata') {
          metadata = await readMetadataFull(path);
        } else {
          const fileSize = (await RNFS.stat(path)).size;
          const segmentLength = Math.min(
            test === 'head' ? 128 * 1024 : 256 * 1024,
            fileSize
          );
          const position = test === 'tail' ? fileSize - segmentLength : 0;
          const mimeType = path.endsWith('.flac') ? 'audio/flac' : 'audio/mpeg';
          const base64Segment = await RNFS.read(
            path,
            segmentLength,
            position,
            'base64'
          );
          metadata = await readMetadataFullBuffer(base64Segment, mimeType);
        }
        if (!metadata) {
          output = 'No metadata found.';
        } else {
          const rawLyrics = metadata.rawTags.LYRICS;
          const rawTags = Array.isArray(rawLyrics)
            ? {
                ...metadata.rawTags,
                LYRICS: rawLyrics.map((value) =>
                  typeof value === 'string' ? previewText(value) : value
                ),
              }
            : metadata.rawTags;
          output = JSON.stringify(
            {
              ...metadata,
              lyrics: metadata.lyrics?.map(previewText),
              rawTags,
              picture: metadata.picture?.map(({ data, ...picture }) => ({
                ...picture,
                data: `[base64 ${data.length} chars]`,
              })),
            },
            null,
            2
          );
        }
      } else if (test === 'picture') {
        const picture = await readPic(path, false);
        output = picture
          ? `Embedded picture read: ${picture.format}${picture.type ? ` (${picture.type})` : ''}, ${picture.data.length} base64 characters.`
          : 'No embedded picture found.';
      } else if (test === 'lyric') {
        const lyric = await readLyric(path, false);
        const length = Array.from(lyric).length;
        output = lyric
          ? `${previewText(lyric)}\nTotal: ${length} characters.`
          : 'No embedded lyrics found.';
      } else {
        const extension = path.substring(path.lastIndexOf('.') + 1);
        const target = `${RNFS.CachesDirectoryPath}/metadata-write-test.${extension}`;
        if (await RNFS.exists(target)) await RNFS.unlink(target);
        await RNFS.copyFile(path, target);

        const expectedTitle = `TagLib write test ${extension}`;
        const expectedLyrics = 'Local metadata write verification';
        await writeMetadata(target, {
          title: expectedTitle,
          lyrics: expectedLyrics,
        });
        const saved = await readMetadataFull(target);
        const lyricsSaved = saved?.lyrics?.some((value) =>
          value.includes(expectedLyrics)
        );
        if (!saved || saved.title !== expectedTitle || !lyricsSaved) {
          throw new Error('Written title or lyrics did not match on readback.');
        }
        output = JSON.stringify(
          {
            passed: true,
            title: saved.title,
            lyrics: saved.lyrics?.map(previewText),
            testCopy: target,
          },
          null,
          2
        );
      }
      setResults((current) => ({
        ...current,
        [resultKey]: output,
      }));
    } catch (error) {
      setResults((current) => ({
        ...current,
        [resultKey]: error instanceof Error ? error.message : String(error),
      }));
    } finally {
      setLoading(null);
    }
  }

  return (
    <ScrollView contentContainerStyle={styles.container}>
      <Text style={styles.heading}>TagLib sample reader</Text>
      {samples.map((sample) => (
        <View key={sample.path} style={styles.sample}>
          <Text style={styles.sectionHeading}>{sample.label}</Text>
          {tests.map((test) => {
            const resultKey = `${sample.path}:${test.key}`;
            return (
              <View key={test.key} style={styles.sample}>
                <Pressable
                  accessibilityRole="button"
                  disabled={loading !== null}
                  onPress={() => runTest(sample.path, test.key)}
                  style={styles.button}
                >
                  <Text style={styles.buttonText}>{test.label}</Text>
                  {loading === resultKey ? (
                    <ActivityIndicator color="#fff" />
                  ) : null}
                </Pressable>
                {results[resultKey] ? (
                  <Text selectable style={styles.result}>
                    {results[resultKey]}
                  </Text>
                ) : null}
              </View>
            );
          })}
        </View>
      ))}
    </ScrollView>
  );
}

const styles = StyleSheet.create({
  container: {
    padding: 20,
    gap: 16,
    backgroundColor: '#f4f6f7',
  },
  heading: {
    color: '#182b32',
    fontSize: 22,
    fontWeight: '700',
  },
  sectionHeading: {
    color: '#182b32',
    fontSize: 17,
    fontWeight: '700',
  },
  sample: {
    gap: 10,
  },
  button: {
    minHeight: 48,
    paddingHorizontal: 16,
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    backgroundColor: '#176b5b',
    borderRadius: 6,
  },
  buttonText: {
    color: '#fff',
    fontSize: 15,
    fontWeight: '600',
  },
  result: {
    padding: 12,
    color: '#182b32',
    fontFamily: 'monospace',
    fontSize: 12,
    backgroundColor: '#fff',
    borderRadius: 4,
  },
});
