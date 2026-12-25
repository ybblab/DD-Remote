// SPDX-FileCopyrightText: 2026 ybblab
// SPDX-License-Identifier: Apache-2.0

package core

import (
	"encoding/json"
	"errors"
	"os"
	"sync"
	"time"
)

// The Android helper keeps the same cache in host/android/tsnet/derp_cache.go; change both together.

// Matches tailcat's internal freshness window so cache hit checks reflect actual network fetches.
const derpMapFreshness = time.Hour

type derpCacheEntry struct {
	Data     json.RawMessage `json:"data"`
	ETag     string          `json:"etag,omitempty"`
	StoredAt time.Time       `json:"storedAt"`
}

type derpCacheFile struct {
	Entries map[string]derpCacheEntry `json:"entries"`
}

// derpMapCache implements tailcat.DERPMapCache on disk with an in-memory mirror.
// It stores only the public DERP relay directory (never keys or tokens).
type derpMapCache struct {
	mu      sync.Mutex
	path    string
	loaded  bool
	entries map[string]derpCacheEntry
	now     func() time.Time
}

func openDERPMapCache(path string) *derpMapCache {
	return &derpMapCache{
		path:    path,
		entries: map[string]derpCacheEntry{},
		now:     time.Now,
	}
}

func (c *derpMapCache) loadLocked() {
	if c.loaded {
		return
	}
	c.loaded = true
	if c.path == "" {
		return
	}
	raw, err := os.ReadFile(c.path)
	if err != nil {
		return
	}
	var file derpCacheFile
	if json.Unmarshal(raw, &file) != nil || len(file.Entries) == 0 {
		return
	}
	for u, e := range file.Entries {
		if len(e.Data) > 0 && json.Valid(e.Data) {
			c.entries[u] = e
		}
	}
}

func (c *derpMapCache) Get(url string) (data []byte, etag string, storedAt time.Time, ok bool) {
	c.mu.Lock()
	defer c.mu.Unlock()
	c.loadLocked()
	e, found := c.entries[url]
	if !found || len(e.Data) == 0 || !json.Valid(e.Data) {
		return nil, "", time.Time{}, false
	}
	return append([]byte(nil), e.Data...), e.ETag, e.StoredAt, true
}

func (c *derpMapCache) Put(url string, data []byte, etag string) error {
	if len(data) == 0 || !json.Valid(data) {
		return errors.New("invalid DERP map JSON")
	}
	c.mu.Lock()
	defer c.mu.Unlock()
	c.loadLocked()
	c.entries[url] = derpCacheEntry{
		Data:     append(json.RawMessage(nil), data...),
		ETag:     etag,
		StoredAt: c.now(),
	}
	if c.path == "" {
		return nil
	}
	raw, err := json.Marshal(derpCacheFile{Entries: c.entries})
	if err != nil {
		return err
	}
	return writeFileAtomic(c.path, raw, 0o600)
}

func (c *derpMapCache) isFresh(url string) bool {
	if c == nil {
		return false
	}
	c.mu.Lock()
	defer c.mu.Unlock()
	c.loadLocked()
	e, ok := c.entries[url]
	if !ok || len(e.Data) == 0 || !json.Valid(e.Data) {
		return false
	}
	return c.now().Sub(e.StoredAt) < derpMapFreshness
}

// freshDERPMapCache bypasses cached reads once while persisting the refreshed map to inner.
type freshDERPMapCache struct {
	inner *derpMapCache
}

func (c freshDERPMapCache) Get(string) ([]byte, string, time.Time, bool) {
	return nil, "", time.Time{}, false
}

func (c freshDERPMapCache) Put(url string, data []byte, etag string) error {
	if c.inner == nil {
		return nil
	}
	return c.inner.Put(url, data, etag)
}
