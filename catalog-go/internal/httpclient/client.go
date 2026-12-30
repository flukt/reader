// Package httpclient — HTTP-клиент с User-Agent, ретраями и throttling по хостам.
package httpclient

import (
	"context"
	"fmt"
	"io"
	"net/http"
	"net/url"
	"strings"
	"sync"
	"time"
)

// DefaultUserAgent — браузерный UA; многие зеркала отдают 403 на дефолтный Go UA.
const DefaultUserAgent = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 " +
	"(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

const maxAttempts = 3

// Client обёртка над http.Client с повторами и ограничением частоты запросов к одному хосту.
type Client struct {
	http        *http.Client
	userAgent   string
	minInterval time.Duration

	mu   sync.Mutex
	last map[string]time.Time
}

// New создаёт клиент. minInterval — минимальный интервал между запросами к одному хосту
// (в тестах передавайте малое значение).
func New(userAgent string, timeout, minInterval time.Duration) *Client {
	if userAgent == "" {
		userAgent = DefaultUserAgent
	}
	return &Client{
		http:        &http.Client{Timeout: timeout},
		userAgent:   userAgent,
		minInterval: minInterval,
		last:        map[string]time.Time{},
	}
}

// GetBody выполняет GET с ретраями на 5xx/429 и сетевые ошибки, возвращает тело ответа.
func (c *Client) GetBody(ctx context.Context, rawURL string) ([]byte, error) {
	var lastErr error
	for attempt := 1; attempt <= maxAttempts; attempt++ {
		c.throttle(rawURL)

		req, err := http.NewRequestWithContext(ctx, http.MethodGet, rawURL, nil)
		if err != nil {
			return nil, fmt.Errorf("build request %s: %w", rawURL, err)
		}
		req.Header.Set("User-Agent", c.userAgent)
		req.Header.Set("Accept", "text/html,application/xhtml+xml")

		resp, err := c.http.Do(req)
		if err != nil {
			lastErr = err
			c.sleepBackoff(attempt)
			continue
		}

		body, readErr := io.ReadAll(resp.Body)
		resp.Body.Close()
		if readErr != nil {
			lastErr = readErr
			c.sleepBackoff(attempt)
			continue
		}

		switch {
		case resp.StatusCode >= 200 && resp.StatusCode < 300:
			return body, nil
		case resp.StatusCode == http.StatusTooManyRequests || resp.StatusCode >= 500:
			lastErr = fmt.Errorf("status %d", resp.StatusCode)
			c.sleepBackoff(attempt)
		default:
			// 4xx (кроме 429) — ретраить бессмысленно.
			return nil, fmt.Errorf("request %s: unexpected status %d", rawURL, resp.StatusCode)
		}
	}
	return nil, fmt.Errorf("request %s failed after %d attempts: %w", rawURL, maxAttempts, lastErr)
}

func (c *Client) throttle(rawURL string) {
	host := hostOf(rawURL)
	if host == "" || c.minInterval <= 0 {
		return
	}
	c.mu.Lock()
	last, ok := c.last[host]
	c.last[host] = time.Now()
	c.mu.Unlock()

	if !ok {
		return
	}
	if wait := c.minInterval - time.Since(last); wait > 0 {
		time.Sleep(wait)
	}
}

func (c *Client) sleepBackoff(attempt int) {
	wait := time.Duration(attempt*attempt) * 100 * time.Millisecond
	time.Sleep(wait)
}

func hostOf(rawURL string) string {
	if u, err := url.Parse(rawURL); err == nil {
		return u.Host
	}
	// Фолбэк для не-URL-строк.
	if idx := strings.Index(rawURL, "://"); idx >= 0 {
		rest := rawURL[idx+3:]
		if slash := strings.IndexByte(rest, '/'); slash >= 0 {
			rest = rest[:slash]
		}
		return rest
	}
	return ""
}