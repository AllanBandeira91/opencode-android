/* Fase 1 probe binary: shipped as jniLibs/arm64-v8a/libhello.so and
 * executed from nativeLibraryDir to validate the packaging strategy. */
#include <stdio.h>
#include <unistd.h>
#include <sys/utsname.h>

int main(void) {
    struct utsname u;
    uname(&u);
    printf("hello from native ELF\n");
    printf("sysname=%s machine=%s release=%s\n", u.sysname, u.machine, u.release);
    printf("pid=%d uid=%d\n", (int)getpid(), (int)getuid());
    return 0;
}
