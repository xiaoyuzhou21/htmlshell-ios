#include "../unzip_min.h"
#include <stdio.h>
int main(int argc, char **argv) { (void)argc;
    char err[1024] = {0}; int count = 0;
    int rc = hs_unzip(argv[1], argv[2], err, sizeof(err), &count);
    printf("rc=%d count=%d err=%s\n", rc, count, err);
    return rc;
}
