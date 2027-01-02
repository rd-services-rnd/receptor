package main

import (
	"bufio"
	"bytes"
	"encoding/json"
	"net"
	"os"
	"path/filepath"
	"strings"
	"testing"
)

func TestPhotoReplacement(t *testing.T) {
	for _, action := range []string{"discard", "disconnect", "commit"} {
		for _, initial := range []string{"", "old"} {
			t.Run(action+"-"+initial, func(t *testing.T) {
				home := t.TempDir()
				t.Setenv("HOME", home)
				path := filepath.Join(home, "photo.jpg")
				if initial != "" {
					if err := os.WriteFile(path, []byte(initial), 0600); err != nil {
						t.Fatal(err)
					}
				}
				check := func(want string) {
					data, err := os.ReadFile(path)
					if (want == "" && !os.IsNotExist(err)) || string(data) != want {
						t.Errorf("expected %q, got %q, %v", want, data, err)
					}
				}
				sock := fakeBroker(t, func(_ hello, r *bufio.Reader, w net.Conn) {
					send(w, frame{T: framePhotoStage, Path: path})
					send(w, frame{T: frameFileData, D: base64Encode([]byte("new"))})
					send(w, frame{T: frameFileClose})
					dec := json.NewDecoder(r)
					var got frame
					if dec.Decode(&got) != nil || got.T != framePhotoReady {
						t.Error("missing stage acknowledgement")
						return
					}
					check(initial)
					switch action {
					case "disconnect":
						return
					case "discard":
						send(w, frame{T: framePhotoDiscard})
						send(w, frame{T: frameExit, C: code(exitDenied)})
					case "commit":
						send(w, frame{T: framePhotoCommit})
						if dec.Decode(&got) != nil || got.T != framePhotoSaved {
							t.Error("missing commit acknowledgement")
							return
						}
						send(w, frame{T: frameExit, C: code(exitOK)})
					}
				})
				t.Setenv("RECEPTOR_SOCKET", sock)
				var out, stderr bytes.Buffer
				status := run([]string{"cam", "photo"}, strings.NewReader(""), &out, &stderr)
				if (status == exitOK) != (action == "commit") {
					t.Fatalf("exit %d: %s", status, stderr.String())
				}
				if action == "commit" {
					initial = "new"
				}
				check(initial)
				entries, err := os.ReadDir(home)
				if err != nil {
					t.Fatal(err)
				}
				for _, e := range entries {
					if e.Name() != "photo.jpg" {
						t.Errorf("unexpected %s", e.Name())
					}
				}
			})
		}
	}
}
