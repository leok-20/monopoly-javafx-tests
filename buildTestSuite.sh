#!/usr/bin/env bash
#
# buildTestSuite.sh - build and regression-test the Monopoly project,
# then email the result.
#
# Usage:   ./buildTestSuite.sh recipient@example.com
# Needs:   Java 17, Maven (mvn) and curl on PATH
# Email:   SMTP settings are read from email.env (see email.env.example)

# Check the email parameter
if [ $# -ne 1 ]; then
    echo "Usage: $0 <recipient-email>"
    exit 2
fi
RECIPIENT="$1"

if [[ "$RECIPIENT" != *@*.* ]]; then
    echo "Error: '$RECIPIENT' not valid email address"
    exit 2
fi

# Run from the repo root
cd "$(dirname "$0")" || exit 2
POM="monopoly/pom.xml"

# Load email settings (gitignored, optional)
if [ -f "email.env" ]; then
    source "email.env"
fi

BUILD_OK=False
TESTS_OK=False

# Build software under test + test code
echo "Building software under test and test code..."
if mvn -B -f "$POM" clean test-compile > build.log 2>&1; then
    BUILD_OK=True
fi

# Run the test suite (only if the build worked)
if [ "$BUILD_OK" = True ]; then
    echo "Running test suite..."
    if mvn -B -f "$POM" test > test.log 2>&1; then
        TESTS_OK=True
    fi
else
    echo "Build failed - skipping tests (see build.log)"
fi

# Print the status
echo ""
echo "======= Regression Results ======="
echo "Did build run:  $BUILD_OK"
echo "Did tests pass: $TESTS_OK"
echo "=================================="

# Email the status
if [ -z "$SMTP_URL" ] || [ -z "$SMTP_USER" ] || [ -z "$SMTP_PASS" ] || [ -z "$SMTP_FROM" ]; then
    echo "email.env missing or incomplete - email NOT sent"
else
    MSG_FILE=$(mktemp)
    cat > "$MSG_FILE" <<EOF
From: $SMTP_FROM
To: $RECIPIENT
Subject: Monopoly regression results - $(date '+%Y-%m-%d %H:%M')

Did build run: $BUILD_OK |

Did tests pass: $TESTS_OK
EOF

    if curl -sS --ssl-reqd --crlf \
            --url "$SMTP_URL" \
            --user "$SMTP_USER:$SMTP_PASS" \
            --mail-from "$SMTP_FROM" \
            --mail-rcpt "$RECIPIENT" \
            --upload-file "$MSG_FILE"; then
        echo "Status emailed to $RECIPIENT"
    else
        echo "Failed to send email"
    fi
    rm -f "$MSG_FILE"
fi

# Exit code: 0 = all good, 1 = something failed
if [ "$BUILD_OK" = True ] && [ "$TESTS_OK" = True ]; then
    exit 0
else
    exit 1
fi
