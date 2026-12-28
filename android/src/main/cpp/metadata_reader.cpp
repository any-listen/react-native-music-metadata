#include "metadata_reader.h"

#include "metadata_utils.h"

#include <cstdlib>
#include <string>
#include <vector>

#include <ape/apeproperties.h>
#include <fileref.h>
#include <flac/flacproperties.h>
#include <mp4/mp4properties.h>
#include <riff/aiff/aiffproperties.h>
#include <riff/wav/wavproperties.h>
#include <tag.h>
#include <tbytevector.h>
#include <tiostream.h>
#include <tpropertymap.h>
#include <tvariant.h>

#include <sys/stat.h>

namespace {

const TagLib::StringList *findProperty(const TagLib::PropertyMap &properties, const char *key)
{
  const auto iterator = properties.find(TagLib::String(key));
  if(iterator == properties.end()) return nullptr;
  return &iterator->second;
}

std::string firstPropertyValue(const TagLib::PropertyMap &properties, const char *key)
{
  const auto *list = findProperty(properties, key);
  if(list == nullptr || list->isEmpty()) return {};
  return list->front().to8Bit(true);
}

long long parseInteger(const std::string &value)
{
  if(value.empty()) return -1;
  char *end = nullptr;
  const long long parsed = std::strtoll(value.c_str(), &end, 10);
  return end == value.c_str() ? -1 : parsed;
}

int bitsPerSample(const TagLib::FileRef &file)
{
  const auto *audio = file.audioProperties();
  if(auto *properties = dynamic_cast<const TagLib::FLAC::Properties *>(audio))
    return properties->bitsPerSample();
  if(auto *properties = dynamic_cast<const TagLib::RIFF::WAV::Properties *>(audio))
    return properties->bitsPerSample();
  if(auto *properties = dynamic_cast<const TagLib::RIFF::AIFF::Properties *>(audio))
    return properties->bitsPerSample();
  if(auto *properties = dynamic_cast<const TagLib::APE::Properties *>(audio))
    return properties->bitsPerSample();
  if(auto *properties = dynamic_cast<const TagLib::MP4::Properties *>(audio))
    return properties->bitsPerSample();
  return 0;
}

void appendSeconds(std::string &out, int milliseconds)
{
  const int wholeSeconds = milliseconds / 1000;
  const int fraction = milliseconds % 1000;
  out += std::to_string(wholeSeconds);
  if(fraction == 0) return;
  char digits[4] = {
    '.',
    static_cast<char>('0' + fraction / 100),
    static_cast<char>('0' + (fraction / 10) % 10),
    static_cast<char>('0' + fraction % 10),
  };
  size_t length = 4;
  while(length > 2 && digits[length - 1] == '0') --length;
  out.append(digits, length);
}

bool appendPictureJson(std::string &out, const TagLib::VariantMap &picture)
{
  const auto data = picture.value(TagLib::String("data")).toByteVector();
  if(data.isEmpty() || static_cast<size_t>(data.size()) > musicmetadata::kMaxPictureBytes)
    return false;
  const auto *bytes = reinterpret_cast<const unsigned char *>(data.data());
  auto format = picture.value(TagLib::String("mimeType")).toString().to8Bit(true);
  if(format.empty()) format = musicmetadata::imageMimeType(bytes, data.size());
  const auto type = picture.value(TagLib::String("pictureType")).toString().to8Bit(true);
  out += "{\"format\":";
  musicmetadata::appendJsonString(out, format);
  out += ",\"data\":\"";
  musicmetadata::appendBase64(out, bytes, data.size());
  out.push_back('"');
  if(!type.empty()) {
    out += ",\"type\":";
    musicmetadata::appendJsonString(out, type);
  }
  out.push_back('}');
  return true;
}

std::string picturesJson(const TagLib::FileRef &file)
{
  std::string result = "[";
  size_t pictureCount = 0;
  for(const auto &picture : file.complexProperties(TagLib::String("PICTURE"))) {
    if(pictureCount >= musicmetadata::kMaxPictureCount) break;
    const size_t start = result.size();
    if(pictureCount != 0) result.push_back(',');
    if(!appendPictureJson(result, picture)) {
      result.resize(start);
      continue;
    }
    ++pictureCount;
  }
  result.push_back(']');
  return result;
}

std::string buildMetadataJson(
  const TagLib::FileRef &file,
  const std::string &ext,
  long long size,
  bool full,
  bool skipCovers)
{
  const auto properties = file.properties();
  const TagLib::Tag *basicTag = file.tag();

  std::vector<std::string> artists;
  if(const auto *artistList = findProperty(properties, "ARTIST")) {
    artists.reserve(artistList->size());
    for(const auto &value : *artistList)
      artists.push_back(value.to8Bit(true));
  }
  if(artists.empty() && basicTag != nullptr && !basicTag->artist().isEmpty())
    artists.push_back(basicTag->artist().to8Bit(true));

  std::string title = firstPropertyValue(properties, "TITLE");
  if(title.empty() && basicTag != nullptr) title = basicTag->title().to8Bit(true);
  std::string album = firstPropertyValue(properties, "ALBUM");
  if(album.empty() && basicTag != nullptr) album = basicTag->album().to8Bit(true);
  const std::string date = firstPropertyValue(properties, "DATE");
  std::string yearValue = firstPropertyValue(properties, "YEAR");
  if(yearValue.empty() && basicTag != nullptr && basicTag->year() > 0)
    yearValue = std::to_string(basicTag->year());
  if(yearValue.empty()) yearValue = date;
  const long long year = yearValue.size() >= 4 ? parseInteger(yearValue.substr(0, 4)) : -1;
  std::string track = firstPropertyValue(properties, "TRACKNUMBER");
  if(track.empty() && basicTag != nullptr && basicTag->track() > 0)
    track = std::to_string(basicTag->track());
  const std::string disc = firstPropertyValue(properties, "DISCNUMBER");

  std::string result;
  result.reserve(512);
  result += "{\"title\":";
  musicmetadata::appendJsonString(result, title);
  result += ",\"artists\":";
  musicmetadata::appendJsonStringArray(result, artists);
  result += ",\"album\":";
  musicmetadata::appendJsonString(result, album);
  result += ",\"type\":";
  musicmetadata::appendJsonString(result, ext);
  result += ",\"ext\":";
  musicmetadata::appendJsonString(result, ext);
  result += ",\"size\":";
  result += std::to_string(size);
  result += ",\"lossless\":";
  result += (musicmetadata::isLosslessExtension(ext) ? '1' : '0');
  result += ",\"picture\":";
  if(skipCovers) result += "[]";
  else result += picturesJson(file);
  if(!date.empty()) {
    result += ",\"date\":";
    musicmetadata::appendJsonString(result, date);
  }
  if(year >= 0) {
    result += ",\"year\":";
    result += std::to_string(year);
  }
  const std::string releaseDate = firstPropertyValue(properties, "ORIGINALDATE");
  if(!releaseDate.empty()) {
    result += ",\"releaseDate\":";
    musicmetadata::appendJsonString(result, releaseDate);
  }
  const long long trackNumber = parseInteger(track);
  if(trackNumber >= 0) {
    result += ",\"trackNumber\":";
    result += std::to_string(trackNumber);
  }
  const long long discNumber = parseInteger(disc);
  if(discNumber >= 0) {
    result += ",\"discNumber\":";
    result += std::to_string(discNumber);
  }
  if(const auto *audio = file.audioProperties()) {
    if(audio->bitrate() > 0) {
      result += ",\"bitrate\":";
      result += std::to_string(audio->bitrate());
    }
    if(audio->lengthInMilliseconds() > 0) {
      result += ",\"duration\":";
      appendSeconds(result, audio->lengthInMilliseconds());
    }
  }
  const int sampleBits = bitsPerSample(file);
  if(sampleBits > 0) {
    result += ",\"bitsPerSample\":";
    result += std::to_string(sampleBits);
  }
  if(full) {
    result += ",\"lyrics\":[";
    bool firstLyric = true;
    if(const auto *lyricList = findProperty(properties, "LYRICS")) {
      for(const auto &entry : *lyricList) {
        if(!firstLyric) result.push_back(',');
        firstLyric = false;
        musicmetadata::appendJsonString(result, entry.to8Bit(true));
      }
    }
    result += "],\"rawTags\":{";
    bool firstProperty = true;
    for(const auto &[key, entries] : properties) {
      if(!firstProperty) result.push_back(',');
      firstProperty = false;
      musicmetadata::appendJsonString(result, key.to8Bit(true));
      result += ":[";
      bool firstEntry = true;
      for(const auto &entry : entries) {
        if(!firstEntry) result.push_back(',');
        firstEntry = false;
        musicmetadata::appendJsonString(result, entry.to8Bit(true));
      }
      result.push_back(']');
    }
    result += "}}";
  }
  else {
    result.push_back('}');
  }
  return result;
}

} // namespace

namespace musicmetadata {

std::string readMetadataJson(const std::string &path, bool full, bool skipCovers)
{
  TagLib::FileRef file(path.c_str(), true, TagLib::AudioProperties::Fast);
  if(file.isNull()) return {};
  struct stat fileInfo {};
  const long long size = stat(path.c_str(), &fileInfo) == 0
    ? static_cast<long long>(fileInfo.st_size)
    : 0;
  return buildMetadataJson(file, extensionFromPath(path), size, full, skipCovers);
}

std::string readMetadataJson(
  TagLib::IOStream *stream,
  const std::string &extension,
  bool full,
  bool skipCovers)
{
  if(stream == nullptr) return {};
  TagLib::FileRef file(stream, true, TagLib::AudioProperties::Fast);
  if(file.isNull()) return {};
  return buildMetadataJson(
    file,
    extension,
    static_cast<long long>(stream->length()),
    full,
    skipCovers);
}

std::string readPictureJson(const std::string &path)
{
  TagLib::FileRef file(path.c_str(), false);
  if(file.isNull()) return {};
  for(const auto &picture : file.complexProperties(TagLib::String("PICTURE"))) {
    std::string result;
    if(appendPictureJson(result, picture)) return result;
  }
  return {};
}

std::string readLyricsText(const std::string &path)
{
  TagLib::FileRef file(path.c_str(), false);
  return file.isNull() ? std::string{} : firstPropertyValue(file.properties(), "LYRICS");
}

} // namespace musicmetadata
