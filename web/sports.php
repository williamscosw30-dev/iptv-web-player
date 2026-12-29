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
    'soccer/eng.1', 'soccer/esp.1', 'soccer/ita.1', 'soccer/ger.1',
    'soccer/fra.1', 'soccer/uefa.champions', 'soccer/uefa.europa', 'soccer/usa.1',
    'basketball/nba', 'football/nfl', 'hockey/nhl', 'baseball/mlb',
];
$league = $_GET['league'] ?? '';
$date = $_GET['date'] ?? '';
if (!is_string($league) || !in_array($league, $leagues, true)
    || !is_string($date) || !preg_match('/^\d{8}$/', $date)) {
    http_response_code(400);
    echo json_encode(['error' => 'Liga o fecha no válida']);
    exit;
}

$url = 'https://site.api.espn.com/apis/site/v2/sports/' . $league . '/scoreboard?dates=' . $date;
$context = stream_context_create([
    'http' => [
        'method' => 'GET',
        'header' => "User-Agent: Mozilla/5.0\r\nAccept: application/json\r\n",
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
