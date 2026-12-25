#include "jni_helpers.h"

#include <cstdint>

namespace musicmetadata {

std::string toUtf8(JNIEnv *env, jstring value)
{
  if(value == nullptr) return {};
  const jsize length = env->GetStringLength(value);
  if(length <= 0) return {};
  const jchar *chars = env->GetStringChars(value, nullptr);
  if(chars == nullptr) return {};
  std::string result;
  result.reserve(static_cast<size_t>(length) + static_cast<size_t>(length) / 2 + 1);
  for(jsize index = 0; index < length; ++index) {
    uint32_t codepoint = chars[index];
    if(codepoint >= 0xd800 && codepoint <= 0xdbff) {
      if(index + 1 < length && chars[index + 1] >= 0xdc00 && chars[index + 1] <= 0xdfff) {
        codepoint = 0x10000 + ((codepoint - 0xd800) << 10) + (chars[++index] - 0xdc00);
      }
      else {
        codepoint = 0xfffd;
      }
    }
    else if(codepoint >= 0xdc00 && codepoint <= 0xdfff) {
      codepoint = 0xfffd;
    }
    if(codepoint <= 0x7f) {
      result.push_back(static_cast<char>(codepoint));
    }
    else if(codepoint <= 0x7ff) {
      result.push_back(static_cast<char>(0xc0 | (codepoint >> 6)));
      result.push_back(static_cast<char>(0x80 | (codepoint & 0x3f)));
    }
    else if(codepoint <= 0xffff) {
      result.push_back(static_cast<char>(0xe0 | (codepoint >> 12)));
      result.push_back(static_cast<char>(0x80 | ((codepoint >> 6) & 0x3f)));
      result.push_back(static_cast<char>(0x80 | (codepoint & 0x3f)));
    }
    else {
      result.push_back(static_cast<char>(0xf0 | (codepoint >> 18)));
      result.push_back(static_cast<char>(0x80 | ((codepoint >> 12) & 0x3f)));
      result.push_back(static_cast<char>(0x80 | ((codepoint >> 6) & 0x3f)));
      result.push_back(static_cast<char>(0x80 | (codepoint & 0x3f)));
    }
  }
  env->ReleaseStringChars(value, chars);
  return result;
}

std::vector<std::string> toUtf8Array(JNIEnv *env, jobjectArray values)
{
  std::vector<std::string> result;
  if(values == nullptr) return result;
  const jsize count = env->GetArrayLength(values);
  result.reserve(static_cast<size_t>(count));
  for(jsize index = 0; index < count; ++index) {
    auto value = static_cast<jstring>(env->GetObjectArrayElement(values, index));
    result.push_back(toUtf8(env, value));
    if(value != nullptr) env->DeleteLocalRef(value);
  }
  return result;
}

jstring newJavaString(JNIEnv *env, std::string &value)
{
  std::vector<jchar> result;
  result.reserve(value.size());
  for(size_t index = 0; index < value.size();) {
    const auto firstByte = static_cast<unsigned char>(value[index++]);
    uint32_t codepoint = firstByte;
    size_t continuationCount = 0;
    if((firstByte & 0xe0) == 0xc0) {
      codepoint = firstByte & 0x1f;
      continuationCount = 1;
    }
    else if((firstByte & 0xf0) == 0xe0) {
      codepoint = firstByte & 0x0f;
      continuationCount = 2;
    }
    else if((firstByte & 0xf8) == 0xf0) {
      codepoint = firstByte & 0x07;
      continuationCount = 3;
    }
    else if(firstByte >= 0x80) {
      codepoint = 0xfffd;
    }
    for(size_t continuation = 0; continuation < continuationCount && index < value.size(); ++continuation)
      codepoint = (codepoint << 6) | (static_cast<unsigned char>(value[index++]) & 0x3f);
    if(codepoint > 0x10ffff) codepoint = 0xfffd;
    if(codepoint <= 0xffff) {
      result.push_back(static_cast<jchar>(codepoint));
    }
    else {
      codepoint -= 0x10000;
      result.push_back(static_cast<jchar>(0xd800 + (codepoint >> 10)));
      result.push_back(static_cast<jchar>(0xdc00 + (codepoint & 0x3ff)));
    }
  }
  std::string().swap(value);
  static const jchar empty = 0;
  return env->NewString(result.empty() ? &empty : result.data(), static_cast<jsize>(result.size()));
}

} // namespace musicmetadata
