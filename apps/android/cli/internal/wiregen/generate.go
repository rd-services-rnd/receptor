package wiregen

import (
	"bytes"
	"fmt"
	"go/format"
	"regexp"
	"strconv"
)

func Generate(source []byte) ([]byte, error) {
	bindings := []struct{ kotlin, goName string }{
		{"VERSION", "wireVersion"}, {"OP_COMMAND", "wireCommand"},
		{"OUT", "frameOut"}, {"ERR", "frameErr"}, {"EXIT", "frameExit"}, {"ASK_STDIN", "frameAskStdin"},
		{"STDIN_DATA", "frameStdinData"}, {"STDIN_END", "frameStdinEnd"},
		{"PHOTO_STAGE", "framePhotoStage"},
		{"PHOTO_READY", "framePhotoReady"},
		{"PHOTO_COMMIT", "framePhotoCommit"},
		{"PHOTO_SAVED", "framePhotoSaved"},
		{"PHOTO_DISCARD", "framePhotoDiscard"},
		{"FILE_NEW", "frameFileNew"}, {"FILE_OPEN", "frameFileOpen"}, {"FILE_DATA", "frameFileData"}, {"FILE_CLOSE", "frameFileClose"},
		{"ASK_PATH_KIND", "frameAskPathKind"}, {"PATH_KIND", "framePathKind"},
		{"SHARED_STORAGE", "wireSharedStorage"}, {"SHARED_STORAGE_LINK", "wireSharedStorageLink"},
		{"PATH_KIND_FILE", "wirePathKindFile"}, {"PATH_KIND_FOLDER", "wirePathKindFolder"},
		{"PATH_KIND_MISSING", "wirePathKindMissing"}, {"PATH_KIND_OTHER", "wirePathKindOther"},
	}
	var output bytes.Buffer
	output.WriteString("package main\n\nconst (\n")
	for _, binding := range bindings {
		pattern := regexp.MustCompile(`(?m)^\s*const val ` + binding.kotlin + ` = ("[^"\n]*"|[0-9]+)\s*$`)
		matches := pattern.FindAllSubmatch(source, -1)
		if len(matches) != 1 {
			return nil, fmt.Errorf("expected one Kotlin constant %s, found %d", binding.kotlin, len(matches))
		}
		value := string(matches[0][1])
		if binding.kotlin == "VERSION" {
			if _, err := strconv.Atoi(value); err != nil {
				return nil, fmt.Errorf("invalid wire version: %w", err)
			}
		} else {
			decoded, err := strconv.Unquote(value)
			if err != nil {
				return nil, fmt.Errorf("invalid wire string %s: %w", binding.kotlin, err)
			}
			value = strconv.Quote(decoded)
		}
		fmt.Fprintf(&output, "%s = %s\n", binding.goName, value)
	}
	output.WriteString(")\n")
	return format.Source(output.Bytes())
}
