#include <jni.h>

#include <exception>
#include <stdexcept>
#include <string>

#include "jni_helpers.h"
#include "metadata_reader.h"
#include "metadata_writer.h"
#include "remote_io_stream.h"

namespace {

void throwIllegalState(JNIEnv *env, const char *message)
{
  jclass exceptionClass = env->FindClass("java/lang/IllegalStateException");
  if(exceptionClass == nullptr) return;
  env->ThrowNew(exceptionClass, message);
  env->DeleteLocalRef(exceptionClass);
}

} // namespace

extern "C" JNIEXPORT jstring JNICALL
Java_com_musicmetadata_MusicMetadataModule_nativeReadMetadata(
  JNIEnv *env, jobject, jstring path, jboolean full, jboolean skipCovers)
{
  try {
    auto result = musicmetadata::readMetadataJson(
      musicmetadata::toUtf8(env, path),
      full != 0,
      skipCovers != 0);
    return result.empty() ? nullptr : musicmetadata::newJavaString(env, result);
  }
  catch(...) {
    return nullptr;
  }
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_musicmetadata_MusicMetadataModule_nativeReadMetadataFromSource(
  JNIEnv *env, jobject, jobject source, jstring name, jstring extension,
  jboolean full, jboolean skipCovers)
{
  try {
    musicmetadata::RemoteJniIOStream stream(env, source, musicmetadata::toUtf8(env, name));
    if(!stream.isOpen()) {
      throw std::runtime_error(
        stream.hasError()
          ? stream.errorMessage()
          : std::string("Unable to open the remote metadata stream."));
    }
    auto result = musicmetadata::readMetadataJson(
      &stream,
      musicmetadata::toUtf8(env, extension),
      full != 0,
      skipCovers != 0);
    if(stream.hasError()) {
      throw std::runtime_error(stream.errorMessage());
    }
    return result.empty() ? nullptr : musicmetadata::newJavaString(env, result);
  }
  catch(const std::exception &error) {
    throwIllegalState(env, error.what());
    return nullptr;
  }
  catch(...) {
    throwIllegalState(env, "Unknown native remote metadata read error.");
    return nullptr;
  }
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_musicmetadata_MusicMetadataModule_nativeReadPic(JNIEnv *env, jobject, jstring path)
{
  try {
    auto result = musicmetadata::readPictureJson(musicmetadata::toUtf8(env, path));
    return result.empty() ? nullptr : musicmetadata::newJavaString(env, result);
  }
  catch(...) {
    return nullptr;
  }
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_musicmetadata_MusicMetadataModule_nativeReadLyric(JNIEnv *env, jobject, jstring path)
{
  try {
    auto result = musicmetadata::readLyricsText(musicmetadata::toUtf8(env, path));
    return musicmetadata::newJavaString(env, result);
  }
  catch(...) {
    return nullptr;
  }
}

extern "C" JNIEXPORT void JNICALL
Java_com_musicmetadata_MusicMetadataModule_nativeWriteMetadata(
  JNIEnv *env, jobject, jstring path, jstring title, jobjectArray artists, jstring album,
  jstring date, jstring year, jstring releaseDate, jstring trackNumber, jstring discNumber,
  jstring lyrics, jobjectArray pictures, jobjectArray pictureFormats, jobjectArray pictureTypes,
  jboolean overwrite)
{
  try {
    musicmetadata::MetadataWriteRequest request;
    request.overwrite = overwrite != 0;
    if(title != nullptr) {
      request.hasTitle = true;
      request.title = musicmetadata::toUtf8(env, title);
    }
    if(artists != nullptr) {
      request.hasArtists = true;
      request.artists = musicmetadata::toUtf8Array(env, artists);
    }
    if(album != nullptr) {
      request.hasAlbum = true;
      request.album = musicmetadata::toUtf8(env, album);
    }
    if(date != nullptr) {
      request.hasDate = true;
      request.date = musicmetadata::toUtf8(env, date);
    }
    if(year != nullptr) {
      request.hasYear = true;
      request.year = musicmetadata::toUtf8(env, year);
    }
    if(releaseDate != nullptr) {
      request.hasReleaseDate = true;
      request.releaseDate = musicmetadata::toUtf8(env, releaseDate);
    }
    if(trackNumber != nullptr) {
      request.hasTrackNumber = true;
      request.trackNumber = musicmetadata::toUtf8(env, trackNumber);
    }
    if(discNumber != nullptr) {
      request.hasDiscNumber = true;
      request.discNumber = musicmetadata::toUtf8(env, discNumber);
    }
    if(lyrics != nullptr) {
      request.hasLyrics = true;
      request.lyrics = musicmetadata::toUtf8(env, lyrics);
    }
    request.hasPictures = pictures != nullptr;
    request.pictures = musicmetadata::toUtf8Array(env, pictures);
    request.pictureFormats = musicmetadata::toUtf8Array(env, pictureFormats);
    request.pictureTypes = musicmetadata::toUtf8Array(env, pictureTypes);
    musicmetadata::writeMetadataFile(musicmetadata::toUtf8(env, path), request);
  }
  catch(const std::exception &error) {
    throwIllegalState(env, error.what());
  }
  catch(...) {
    throwIllegalState(env, "Unknown native metadata write error.");
  }
}
