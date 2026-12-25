#include "metadata_utils.h"

#include <algorithm>
#include <array>
#include <cctype>
#include <cstdint>
#include <stdexcept>
#include <string>

namespace {

constexpr char kBase64Alphabet[] =
  "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
constexpr char kHexDigits[] = "0123456789abcdef";

} // namespace

namespace musicmetadata {

void appendJsonString(std::string &out, const std::string &value)
{
  out.reserve(out.size() + value.size() + 2);
  out.push_back('"');
  size_t copyStart = 0;
  for(size_t index = 0; index < value.size(); ++index) {
    const auto character = static_cast<unsigned char>(value[index]);
    const char *escape = nullptr;
    size_t escapeLength = 0;
    char unicodeEscape[6];
    switch(character) {
      case '"': escape = "\\\""; escapeLength = 2; break;
      case '\\': escape = "\\\\"; escapeLength = 2; break;
      case '\b': escape = "\\b"; escapeLength = 2; break;
      case '\f': escape = "\\f"; escapeLength = 2; break;
      case '\n': escape = "\\n"; escapeLength = 2; break;
      case '\r': escape = "\\r"; escapeLength = 2; break;
      case '\t': escape = "\\t"; escapeLength = 2; break;
      default:
        if(character < 0x20) {
          unicodeEscape[0] = '\\';
          unicodeEscape[1] = 'u';
          unicodeEscape[2] = '0';
          unicodeEscape[3] = '0';
          unicodeEscape[4] = kHexDigits[character >> 4];
          unicodeEscape[5] = kHexDigits[character & 0x0f];
          escape = unicodeEscape;
          escapeLength = 6;
        }
    }
    if(escape == nullptr) continue;
    if(index > copyStart)
      out.append(value.data() + copyStart, index - copyStart);
    out.append(escape, escapeLength);
    copyStart = index + 1;
  }
  if(value.size() > copyStart)
    out.append(value.data() + copyStart, value.size() - copyStart);
  out.push_back('"');
}

void appendJsonStringArray(std::string &out, const std::vector<std::string> &values)
{
  out.push_back('[');
  bool first = true;
  for(const auto &value : values) {
    if(!first) out.push_back(',');
    first = false;
    appendJsonString(out, value);
  }
  out.push_back(']');
}

void appendBase64(std::string &out, const unsigned char *data, size_t length)
{
  if(length == 0) return;
  const size_t outputLength = ((length + 2) / 3) * 4;
  const size_t start = out.size();
  out.resize(start + outputLength);
  char *target = out.data() + start;
  size_t sourceIndex = 0;
  size_t targetIndex = 0;
  while(sourceIndex + 3 <= length) {
    const uint32_t block =
      (static_cast<uint32_t>(data[sourceIndex]) << 16) |
      (static_cast<uint32_t>(data[sourceIndex + 1]) << 8) |
      static_cast<uint32_t>(data[sourceIndex + 2]);
    sourceIndex += 3;
    target[targetIndex++] = kBase64Alphabet[(block >> 18) & 0x3f];
    target[targetIndex++] = kBase64Alphabet[(block >> 12) & 0x3f];
    target[targetIndex++] = kBase64Alphabet[(block >> 6) & 0x3f];
    target[targetIndex++] = kBase64Alphabet[block & 0x3f];
  }
  const size_t remaining = length - sourceIndex;
  if(remaining == 1) {
    const uint32_t block = static_cast<uint32_t>(data[sourceIndex]) << 16;
    target[targetIndex++] = kBase64Alphabet[(block >> 18) & 0x3f];
    target[targetIndex++] = kBase64Alphabet[(block >> 12) & 0x3f];
    target[targetIndex++] = '=';
    target[targetIndex++] = '=';
  }
  else if(remaining == 2) {
    const uint32_t block =
      (static_cast<uint32_t>(data[sourceIndex]) << 16) |
      (static_cast<uint32_t>(data[sourceIndex + 1]) << 8);
    target[targetIndex++] = kBase64Alphabet[(block >> 18) & 0x3f];
    target[targetIndex++] = kBase64Alphabet[(block >> 12) & 0x3f];
    target[targetIndex++] = kBase64Alphabet[(block >> 6) & 0x3f];
    target[targetIndex++] = '=';
  }
}

std::vector<unsigned char> fromBase64(const std::string &value)
{
  static const auto table = [] {
    std::array<int8_t, 256> entries{};
    entries.fill(-1);
    constexpr size_t alphabetLength = sizeof(kBase64Alphabet) - 1;
    for(size_t index = 0; index < alphabetLength; ++index)
      entries[static_cast<unsigned char>(kBase64Alphabet[index])] = static_cast<int8_t>(index);
    return entries;
  }();
  std::vector<unsigned char> result;
  result.reserve(value.size() / 4 * 3 + 3);
  int buffer = 0;
  int bits = -8;
  for(unsigned char character : value) {
    if(character == '=') break;
    if(std::isspace(character)) continue;
    const auto decoded = table[character];
    if(decoded < 0)
      throw std::invalid_argument("Picture data is not valid base64.");
    buffer = (buffer << 6) | decoded;
    bits += 6;
    if(bits >= 0) {
      result.push_back(static_cast<unsigned char>((buffer >> bits) & 0xff));
      bits -= 8;
    }
  }
  return result;
}

std::string imageMimeType(const unsigned char *data, size_t length)
{
  if(length >= 3 && data[0] == 0xff && data[1] == 0xd8 && data[2] == 0xff)
    return "image/jpeg";
  if(length >= 8 && data[0] == 0x89 && data[1] == 'P' && data[2] == 'N' && data[3] == 'G')
    return "image/png";
  if(length >= 6 && data[0] == 'G' && data[1] == 'I' && data[2] == 'F')
    return "image/gif";
  if(length >= 12 && data[0] == 'R' && data[1] == 'I' && data[2] == 'F' && data[3] == 'F' &&
     data[8] == 'W' && data[9] == 'E' && data[10] == 'B' && data[11] == 'P')
    return "image/webp";
  return "application/octet-stream";
}

std::string extensionFromPath(const std::string &path)
{
  const size_t slash = path.find_last_of("/\\");
  const size_t dot = path.find_last_of('.');
  if(dot == std::string::npos || (slash != std::string::npos && dot < slash))
    return {};
  std::string result = path.substr(dot + 1);
  std::transform(result.begin(), result.end(), result.begin(), [](unsigned char ch) {
    return static_cast<char>(std::tolower(ch));
  });
  return result;
}

bool isLosslessExtension(const std::string &extension)
{
  static constexpr const char *formats[] = {
    "flac", "wav", "aiff", "aif", "ape", "wv", "alac", "tta", "dsf", "dff",
  };
  for(const auto *format : formats) {
    if(extension == format) return true;
  }
  return false;
}

} // namespace musicmetadata
