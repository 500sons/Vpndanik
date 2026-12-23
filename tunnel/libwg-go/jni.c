/* SPDX-License-Identifier: Apache-2.0
 *
 * Copyright © 2017-2021 Jason A. Donenfeld <Jason@zx2c4.com>. All Rights Reserved.
 *
 * Изменено для Danik VPN: добавлены awgSetProtector и awgReconnect.
 */

#include <jni.h>
#include <pthread.h>
#include <stdlib.h>
#include <string.h>

struct go_string { const char *str; long n; };
extern int awgTurnOn(struct go_string ifname, int tun_fd, struct go_string settings);
extern void awgTurnOff(int handle);
extern int awgReconnect(int handle);
extern char *awgGetConfig(int handle);
extern char *awgVersion();

static JavaVM *vm;
static pthread_mutex_t protector_lock = PTHREAD_MUTEX_INITIALIZER;
static jobject protector;
static jmethodID protect_method;

JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *jvm, void *reserved)
{
	vm = jvm;
	return JNI_VERSION_1_6;
}

int danik_protect(int fd)
{
	JNIEnv *env;
	jobject target = NULL;
	int attached = 0, ret = 0;

	if ((*vm)->GetEnv(vm, (void **)&env, JNI_VERSION_1_6) != JNI_OK) {
		if ((*vm)->AttachCurrentThread(vm, &env, NULL) != JNI_OK)
			return 0;
		attached = 1;
	}
	pthread_mutex_lock(&protector_lock);
	if (protector)
		target = (*env)->NewLocalRef(env, protector);
	pthread_mutex_unlock(&protector_lock);
	if (target) {
		ret = (*env)->CallBooleanMethod(env, target, protect_method, fd);
		if ((*env)->ExceptionCheck(env)) {
			(*env)->ExceptionClear(env);
			ret = 0;
		}
		(*env)->DeleteLocalRef(env, target);
	}
	if (attached)
		(*vm)->DetachCurrentThread(vm);
	return ret;
}

JNIEXPORT void JNICALL Java_org_amnezia_awg_GoBackend_awgSetProtector(JNIEnv *env, jclass c, jobject obj)
{
	jobject old, fresh = NULL;
	jmethodID method = NULL;

	if (obj) {
		jclass cls = (*env)->FindClass(env, "org/amnezia/awg/SocketProtector");
		if (!cls)
			return;
		method = (*env)->GetMethodID(env, cls, "protect", "(I)Z");
		(*env)->DeleteLocalRef(env, cls);
		if (!method)
			return;
		fresh = (*env)->NewGlobalRef(env, obj);
	}
	pthread_mutex_lock(&protector_lock);
	old = protector;
	protector = fresh;
	if (method)
		protect_method = method;
	pthread_mutex_unlock(&protector_lock);
	if (old)
		(*env)->DeleteGlobalRef(env, old);
}

JNIEXPORT jint JNICALL Java_org_amnezia_awg_GoBackend_awgTurnOn(JNIEnv *env, jclass c, jstring ifname, jint tun_fd, jstring settings)
{
	const char *ifname_str = (*env)->GetStringUTFChars(env, ifname, 0);
	size_t ifname_len = (*env)->GetStringUTFLength(env, ifname);
	const char *settings_str = (*env)->GetStringUTFChars(env, settings, 0);
	size_t settings_len = (*env)->GetStringUTFLength(env, settings);
	int ret = awgTurnOn((struct go_string){
		.str = ifname_str,
		.n = ifname_len
	}, tun_fd, (struct go_string){
		.str = settings_str,
		.n = settings_len
	});
	(*env)->ReleaseStringUTFChars(env, ifname, ifname_str);
	(*env)->ReleaseStringUTFChars(env, settings, settings_str);
	return ret;
}

JNIEXPORT void JNICALL Java_org_amnezia_awg_GoBackend_awgTurnOff(JNIEnv *env, jclass c, jint handle)
{
	awgTurnOff(handle);
}

JNIEXPORT jint JNICALL Java_org_amnezia_awg_GoBackend_awgReconnect(JNIEnv *env, jclass c, jint handle)
{
	return awgReconnect(handle);
}

JNIEXPORT jstring JNICALL Java_org_amnezia_awg_GoBackend_awgGetConfig(JNIEnv *env, jclass c, jint handle)
{
	jstring ret;
	char *config = awgGetConfig(handle);
	if (!config)
		return NULL;
	ret = (*env)->NewStringUTF(env, config);
	free(config);
	return ret;
}

JNIEXPORT jstring JNICALL Java_org_amnezia_awg_GoBackend_awgVersion(JNIEnv *env, jclass c)
{
	jstring ret;
	char *version = awgVersion();
	if (!version)
		return NULL;
	ret = (*env)->NewStringUTF(env, version);
	free(version);
	return ret;
}
