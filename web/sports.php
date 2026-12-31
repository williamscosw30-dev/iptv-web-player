<?php
error_reporting(0);
header('Content-Type: application/json; charset=utf-8');
header('Access-Control-Allow-Origin: https://coswbo.com');
header('Access-Control-Allow-Methods: GET, OPTIONS');

if ($_SERVER['REQUEST_METHOD'] === 'OPTIONS') {
    http_response_code(204);
    exit;
}

$leagues = [
    'soccer/eng.1', 'soccer/esp.1', 'soccer/ita.1', 'soccer/ger.1', 'soccer/fra.1',
    'soccer/por.1', 'soccer/eng.2', 'soccer/uefa.champions', 'soccer/conmebol.libertadores',
    'soccer/conmebol.sudamericana', 'soccer/arg.1', 'soccer/bra.1', 'soccer/col.1',
    'soccer/chi.1', 'soccer/uru.1', 'soccer/ecu.1', 'soccer/per.1',
    'basketball/nba', 'basketball/euroleague', 'basketball/bra.1', 'football/nfl', 'mma/ufc',
];
$league = $_GET['league'] ?? '';
$date = $_GET['date'] ?? '';
$mode = $_GET['mode'] ?? 'scoreboard';
if (!is_string($league) || !in_array($league, $leagues, true)
    || !is_string($mode) || !in_array($mode, ['scoreboard', 'standings'], true)
    || ($mode === 'scoreboard' && (!is_string($date) || !preg_match('/^\d{8}$/', $date)))) {
    http_response_code(400);
    echo json_encode(['error' => 'Liga o fecha no válida']);
    exit;
}

$url = 'https://site.api.espn.com/apis/site/v2/sports/' . $league . '/' . $mode;
if ($mode === 'scoreboard') {
    $url .= '?dates=' . $date;
}
$context = stream_context_create([
    'http' => [
        'method' => 'GET',
        'header' => "User-Agent: Mozilla/5.0 (compatible; MASTV/1.0) AppleWebKit/537.36\r\nAccept: application/json\r\n",
        'timeout' => 12,
        'ignore_errors' => true,
        'follow_location' => 1,
        'max_redirects' => 3,
    ],
]);
$response = @file_get_contents($url, false, $context);
$statusLines = array_values(array_filter(
    $http_response_header ?? [],
    static fn($header) => preg_match('/^HTTP\/\S+\s+\d{3}\b/', $header),
));
$status = end($statusLines) ?: '';
if ($response === false || !preg_match('/^HTTP\/\S+\s+2\d{2}\b/', $status) || json_decode($response, true) === null) {
    http_response_code(502);
    echo json_encode(['error' => 'No se pudo obtener la programación deportiva']);
    exit;
}

echo $response;
