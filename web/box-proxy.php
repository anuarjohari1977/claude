<?php
/**
 * LEGALS – jambatan (proxy) ke Box FHSB.
 * Letakkan fail ini dalam folder yang SAMA dengan LEGALS.html.
 * Ia hanya memajukan permintaan ke box.fhsbatwork.com.my (laluan /public.php/ dan /s/ sahaja).
 */
$ALLOWED_HOST = 'box.fhsbatwork.com.my';

$url = isset($_GET['url']) ? $_GET['url'] : '';
if ($url === '') {
    header('Content-Type: text/plain');
    echo function_exists('curl_init') ? 'LEGALS-PROXY-OK' : 'LEGALS-PROXY-NO-CURL';
    exit;
}
$p = parse_url($url);
if (!$p || ($p['scheme'] ?? '') !== 'https' || ($p['host'] ?? '') !== $ALLOWED_HOST
    || !preg_match('#^/(public\.php/|s/)#', $p['path'] ?? '')) {
    http_response_code(400);
    exit('URL tidak dibenarkan');
}

$method = $_SERVER['REQUEST_METHOD'];
if ($method === 'OPTIONS') { http_response_code(204); exit; }

// Header yang dimajukan
$in = function_exists('getallheaders') ? getallheaders() : [];
$fwd = [];
foreach (['Authorization', 'Depth', 'Content-Type', 'X-Requested-With', 'OCS-APIRequest'] as $name) {
    foreach ($in as $k => $v) if (strcasecmp($k, $name) === 0) $fwd[] = "$name: $v";
}
if (!preg_grep('/^Authorization:/i', $fwd) && !empty($_SERVER['HTTP_AUTHORIZATION'])) {
    $fwd[] = 'Authorization: ' . $_SERVER['HTTP_AUTHORIZATION'];
}
if (!preg_grep('/^Authorization:/i', $fwd) && !empty($_SERVER['REDIRECT_HTTP_AUTHORIZATION'])) {
    $fwd[] = 'Authorization: ' . $_SERVER['REDIRECT_HTTP_AUTHORIZATION'];
}

$ch = curl_init($url);
curl_setopt_array($ch, [
    CURLOPT_CUSTOMREQUEST  => $method,
    CURLOPT_HTTPHEADER     => $fwd,
    CURLOPT_RETURNTRANSFER => true,
    CURLOPT_HEADER         => true,
    CURLOPT_FOLLOWLOCATION => true,
    CURLOPT_TIMEOUT        => 300,
]);
if (!in_array($method, ['GET', 'HEAD'], true)) {
    curl_setopt($ch, CURLOPT_POSTFIELDS, file_get_contents('php://input'));
}
$resp = curl_exec($ch);
if ($resp === false) { http_response_code(502); exit('Ralat proxy: ' . curl_error($ch)); }

$code = curl_getinfo($ch, CURLINFO_RESPONSE_CODE);
$hsize = curl_getinfo($ch, CURLINFO_HEADER_SIZE);
$blocks = explode("\r\n\r\n", trim(substr($resp, 0, $hsize)));
$last = end($blocks);
http_response_code($code);
foreach (explode("\r\n", $last) as $h) {
    if (preg_match('/^(Content-Type|Content-Disposition|Last-Modified|ETag):/i', $h)) header($h);
}
echo substr($resp, $hsize);
