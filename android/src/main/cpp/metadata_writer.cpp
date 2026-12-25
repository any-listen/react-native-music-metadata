#include "metadata_writer.h"

#include "metadata_utils.h"

#include <stdexcept>
#include <string>
#include <vector>

#include <fileref.h>
#include <tag.h>
#include <tbytevector.h>
#include <tpropertymap.h>
#include <tvariant.h>

namespace {

TagLib::String tagString(const std::string &value)
{
  return TagLib::String(value, TagLib::String::UTF8);
}

void setProperty(
  TagLib::PropertyMap &properties,
  const char *key,
  const std::string &value)
{
  TagLib::StringList list;
  list.append(tagString(value));
  properties.replace(TagLib::String(key), list);
}

void setArrayProperty(
  TagLib::PropertyMap &properties,
  const char *key,
  const std::vector<std::string> &values)
{
  TagLib::StringList list;
  for(const auto &value : values) list.append(tagString(value));
  properties.replace(TagLib::String(key), list);
}

void appendPictures(
  TagLib::FileRef &file,
  const std::vector<std::string> &encoded,
  const std::vector<std::string> &formats,
  const std::vector<std::string> &types,
  bool overwrite)
{
  if(encoded.size() != formats.size() || encoded.size() != types.size())
    throw std::invalid_argument("Picture data, format, and type arrays must have matching lengths.");
  if(encoded.empty()) {
    if(!overwrite) return;
    bool hasPictures = false;
    for(const auto &key : file.complexPropertyKeys()) {
      if(key == TagLib::String("PICTURE")) {
        hasPictures = true;
        break;
      }
    }
    if(!hasPictures) return;
  }
  TagLib::List<TagLib::VariantMap> pictures;
  if(!overwrite) {
    for(const auto &picture : file.complexProperties(TagLib::String("PICTURE")))
      pictures.append(picture);
  }
  for(size_t index = 0; index < encoded.size(); ++index) {
    if(encoded[index].size() > musicmetadata::kMaxPictureBase64Chars)
      throw std::runtime_error("Embedded picture exceeds the 32 MiB limit.");
    const auto bytes = musicmetadata::fromBase64(encoded[index]);
    if(bytes.empty()) continue;
    if(bytes.size() > musicmetadata::kMaxPictureBytes)
      throw std::runtime_error("Embedded picture exceeds the 32 MiB limit.");
    TagLib::ByteVector data(
      reinterpret_cast<const char *>(bytes.data()),
      static_cast<unsigned int>(bytes.size()));
    TagLib::VariantMap picture;
    picture.insert(TagLib::String("data"), TagLib::Variant(data));
    const auto format = formats[index].empty()
      ? musicmetadata::imageMimeType(bytes.data(), bytes.size())
      : formats[index];
    picture.insert(TagLib::String("mimeType"), TagLib::Variant(tagString(format)));
    picture.insert(TagLib::String("description"), TagLib::Variant(""));
    picture.insert(
      TagLib::String("pictureType"),
      TagLib::Variant(tagString(types[index].empty() ? "Front Cover" : types[index])));
    pictures.append(picture);
  }
  if(!file.setComplexProperties(TagLib::String("PICTURE"), pictures))
    throw std::runtime_error("This audio format does not support embedded pictures.");
}

} // namespace

namespace musicmetadata {

void writeMetadataFile(const std::string &path, const MetadataWriteRequest &request)
{
  TagLib::FileRef file(path.c_str(), false);
  if(file.isNull()) throw std::runtime_error("Unsupported or unreadable audio format.");
  auto properties = file.properties();
  if(request.overwrite) {
    std::vector<TagLib::String> keys;
    keys.reserve(properties.size());
    for(const auto &[key, _] : properties) keys.push_back(key);
    for(const auto &key : keys) properties.erase(key);
    file.removeUnsupportedProperties(properties.unsupportedData());
  }
  if(request.hasTitle) setProperty(properties, "TITLE", request.title);
  if(request.hasArtists) setArrayProperty(properties, "ARTIST", request.artists);
  if(request.hasAlbum) setProperty(properties, "ALBUM", request.album);
  if(request.hasDate) setProperty(properties, "DATE", request.date);
  else if(request.hasYear) setProperty(properties, "DATE", request.year);
  if(request.hasReleaseDate) setProperty(properties, "ORIGINALDATE", request.releaseDate);
  if(request.hasTrackNumber) setProperty(properties, "TRACKNUMBER", request.trackNumber);
  if(request.hasDiscNumber) setProperty(properties, "DISCNUMBER", request.discNumber);
  if(request.hasLyrics) setProperty(properties, "LYRICS", request.lyrics);
  const auto notWritten = file.setProperties(properties);
  if(!notWritten.isEmpty())
    throw std::runtime_error("One or more metadata fields are not supported by this audio format.");
  appendPictures(
    file,
    request.pictures,
    request.pictureFormats,
    request.pictureTypes,
    request.overwrite || request.hasPictures);
  if(!file.save()) throw std::runtime_error("TagLib failed to save audio metadata.");
}

} // namespace musicmetadata
