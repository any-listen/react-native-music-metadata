#pragma once

#include <jni.h>

#include <string>
#include <vector>

namespace musicmetadata {

std::string toUtf8(JNIEnv *env, jstring value);
std::vector<std::string> toUtf8Array(JNIEnv *env, jobjectArray values);
jstring newJavaString(JNIEnv *env, std::string &value);

} // namespace musicmetadata
