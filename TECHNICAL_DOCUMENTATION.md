# ATM Assignment - Technical Documentation

## 1. Overview

This application is a retail-banking ATM simulation implemented as a single project containing:

- Spring Boot REST backend
- React + Vite frontend
- H2 in-memory relational database
- JPA repositories
- Spring Security web filter chain with HTTP Basic/Form Login disabled for the ATM REST API
- BCrypt PIN hashing
- In-memory login sessions
- Automated JUnit/Spring Boot service tests

The application is intentionally stateless across application runs. H2 uses `create-drop`, so customers, balances, debts and transactions are cleared when the application stops.

---

## 2. Software required

### Required versions

| Software | Required | Purpose |
|---|---|---|
| Java JDK | 21+ | Spring Boot backend and tests |
| Maven | 3.9+ | Backend build/test |
| Node.js | 22.x LTS recommended | React/Vite frontend |
| npm | Bundled with Node.js | Frontend dependency installation/build |
| curl | Available in PATH | Startup health checks |

### Official download pages

- Java JDK 21: https://www.oracle.com/java/technologies/downloads/
- Node.js 22 LTS: https://nodejs.org/en/download/
- Apache Maven: https://maven.apache.org/download.cgi

The project uses Node.js 22 because the Vite version in the frontend requires a modern Node.js runtime.

### Verify installation

```bash
java -version
mvn -version
node --version
npm --version
curl --version
```

Expected minimums:

```text
Java:   21+
Maven:  3.9+
Node:   22.x recommended
npm:    bundled with Node
```

---

## 3. High-level architecture

```text
                    +----------------------+
                    |      React UI         |
                    |   Vite development    |
                    |    localhost:5173     |
                    +----------+-----------+
                               |
                         HTTP/JSON REST
                               |
                               v
                    +----------------------+
                    |   Spring Boot API    |
                    |    localhost:8080    |
                    +----------+-----------+
                               |
                               v
                    +----------------------+
                    |      ATMService       |
                    | Business rules /     |
                    | validation / IOUs    |
                    +----------+-----------+
                               |
                 +-------------+-------------+
                 |             |             |
                 v             v             v
          CustomerRepository DebtRepository TransactionRepository
                 |             |             |
                 +-------------+-------------+
                               |
                               v
                    +----------------------+
                    |     H2 in-memory DB   |
                    |       atmdb           |
                    +----------------------+
```

### Runtime flow

#### Registration

```text
React
  -> POST /api/register
  -> ATMController
  -> ATMService.register()
  -> CustomerRepository
  -> H2 customers table
  -> generated 6-digit Customer ID
  -> React displays Customer ID
```

The PIN is BCrypt-hashed before being stored.

#### Login

```text
React
  -> POST /api/login
  -> authenticate Customer ID + PIN
  -> BCrypt password verification
  -> generate session UUID
  -> store session UUID -> Customer ID in memory
  -> return sessionToken + account state
```

#### Deposit

```text
React
  -> POST /api/deposit
  -> authenticated session
  -> ATMService.deposit()
  -> settle customer's outstanding debts first
  -> remaining amount credits balance
  -> save transaction
  -> H2
  -> return latest account state
```

#### Withdraw

```text
React
  -> POST /api/withdraw
  -> validate positive amount
  -> compare with available balance
  -> debit balance
  -> save transaction
```

Withdrawals exceeding the available balance are rejected.

#### Transfer

```text
React
  -> POST /api/transfer
  -> validate target Customer ID
  -> settle opposite debt first
  -> transfer available balance
  -> if requested amount is still outstanding:
       create/update IOU
  -> save transaction
```

This follows the assignment's insufficient-funds behavior.

---

## 4. Database design

H2 URL:

```text
jdbc:h2:mem:atmdb
```

Hibernate:

```text
spring.jpa.hibernate.ddl-auto=create-drop
```

### Main tables

#### customers

Stores:

- generated database ID
- 6-digit Customer ID
- customer name
- current balance
- BCrypt PIN hash

#### debts

Stores:

- debtor
- creditor
- outstanding amount

A debt represents an IOU created when a transfer cannot be completely funded.

#### transactions

Stores:

- transaction ID
- type
- customer
- target customer
- requested amount
- actual amount transferred
- debt/IOU amount
- timestamp

The transaction history endpoint returns the latest 20 records for the logged-in customer ordered by:

```text
createdAt DESC
```

The UI displays these in a grid/table.

---

## 4A. Security configuration reconciliation

An explicit `SecurityConfig` is included in the submission. This is important because the application uses Spring Security/BCrypt for PIN handling but does **not** use browser HTTP Basic authentication.

The security configuration:

- disables HTTP Basic authentication so the browser does not display a username/password popup;
- disables Spring Security form login because the React UI is the login screen;
- disables CSRF for this stateless REST simulation;
- permits the `/api/**` endpoints so the application's own Customer ID + PIN authentication remains in control;
- permits the H2 console for local development;
- keeps the application session token mechanism unchanged;
- does not change ATM transfer, debt, deposit, withdrawal, registration, H2, or transaction-history business logic.

The application-level authentication flow remains:

```text
React Customer ID + PIN
        -> POST /api/login
        -> BCrypt verification
        -> in-memory X-ATM-Session token
        -> authenticated ATM operations
```

The Spring Security layer therefore prevents the unwanted browser Basic Auth challenge without replacing the ATM authentication model.

## 5. Functional requirements implemented

| Original requirement | Implementation |
|---|---|
| `login [name]` | Backward-compatible service method retained |
| Login with customer identity | Customer ID + 4-digit PIN UI/API |
| Create customer if not existing | Legacy `login(name)` behavior retained |
| Customer registration | New Customer screen |
| Generated Customer ID | Unique 6-digit ID |
| PIN | User enters 4-digit PIN |
| Secure PIN storage | BCrypt |
| `deposit [amount]` | REST endpoint + UI |
| `withdraw [amount]` | REST endpoint + UI |
| `transfer [target] [amount]` | REST endpoint + UI using Customer ID |
| `logout` | REST endpoint + UI |
| Insufficient withdrawal | Rejected and UI button disabled |
| Insufficient transfer funds | Partial transfer + IOU |
| Debt settlement | Deposits settle customer's debts first |
| Opposite debt settlement | Transfer settles opposite debt before new debt |
| Customer/balance persistence during run | H2/JPA |
| Transaction history | H2 + REST + React grid |
| Newest transactions first | `createdAt DESC` |
| Transaction export | Client-side CSV export button |
| Multiple-click prevention | Action buttons disabled while request is processing |
| Clean start | H2 `create-drop` + in-memory sessions |
| Build validation | `build.sh` |
| Application startup | `start.sh` |

### Deliberate UI extension

The assignment describes CLI commands but permits a browser-based UI. This submission uses a browser UI and additionally provides Customer ID + PIN authentication to make customer registration and secure login explicit.

The original transfer/debt behavior has not been replaced.

---

## 6. API endpoints

Base URL:

```text
http://localhost:8080/api
```

### GET /api/health

Response:

```json
{
  "status": "UP"
}
```

---

### POST /api/register

Request:

```json
{
  "name": "Alice",
  "pin": "1234"
}
```

Response:

```json
{
  "customerId": "123456",
  "name": "Alice",
  "balance": 0,
  "message": "Customer created successfully. Please save your Customer ID and PIN."
}
```

---

### POST /api/login

Request:

```json
{
  "name": "Alice",
  "customerId": "123456",
  "pin": "1234"
}
```

Response:

```json
{
  "sessionToken": "uuid-value",
  "state": {
    "customerId": "123456",
    "name": "Alice",
    "balance": 0,
    "debts": {},
    "owedFrom": {}
  }
}
```

---

### POST /api/logout

Header:

```text
X-ATM-Session: <sessionToken>
```

Response:

```json
{
  "message": "Logged out"
}
```

---

### GET /api/state

Header:

```text
X-ATM-Session: <sessionToken>
```

Response:

```json
{
  "customerId": "123456",
  "name": "Alice",
  "balance": 100.00,
  "debts": {
    "Bob": 40.00
  }
}
```

---

### POST /api/deposit

Header:

```text
X-ATM-Session: <sessionToken>
Content-Type: application/json
```

Request:

```json
{
  "amount": 100.00
}
```

Response:

```json
{
  "customerId": "123456",
  "name": "Alice",
  "balance": 100.00,
  "debts": {}
}
```

---

### POST /api/withdraw

Header:

```text
X-ATM-Session: <sessionToken>
Content-Type: application/json
```

Request:

```json
{
  "amount": 40.00
}
```

Response:

```json
{
  "customerId": "123456",
  "name": "Alice",
  "balance": 60.00,
  "debts": {}
}
```

If the amount exceeds the balance, the API rejects the request.

---

### POST /api/transfer

Header:

```text
X-ATM-Session: <sessionToken>
Content-Type: application/json
```

Request:

```json
{
  "targetCustomerId": "654321",
  "amount": 100.00
}
```

Response:

```json
{
  "customerId": "123456",
  "name": "Alice",
  "balance": 0.00,
  "debts": {
    "Bob": 70.00
  }
}
```

The exact balance/debt values depend on the sender's available funds and existing opposite debts.

---

### GET /api/transactions

Header:

```text
X-ATM-Session: <sessionToken>
```

Response:

```json
[
  {
    "id": 3,
    "type": "TRANSFER",
    "customer": "Alice",
    "target": "Bob",
    "amount": 100.00,
    "actualAmount": 30.00,
    "debtAmount": 70.00,
    "createdAt": "2026-08-13T14:30:00Z"
  },
  {
    "id": 2,
    "type": "DEPOSIT",
    "customer": "Alice",
    "target": null,
    "amount": 30.00,
    "actualAmount": 30.00,
    "debtAmount": 0.00,
    "createdAt": "2026-08-13T14:29:00Z"
  }
]
```

The API returns newest transactions first.

---

## 7. Transaction history export

The UI contains:

```text
Transaction history
[Export CSV]
```

The grid contains:

- Date & Time
- Type
- Customer
- Target
- Requested Amount
- Actual Amount
- Debt / IOU
- Status

The export button creates a CSV file in the browser for the currently displayed transaction records.

No new database or external storage is introduced for export.

---

## 8. How to run

### Build and validate

From the project root:

```bash
./build.sh
```

The build script:

1. Checks Java
2. Checks Maven
3. Builds and tests Spring Boot
4. Checks Node.js and npm
5. Runs `npm install`
6. Builds React with Vite

A failure stops at the relevant stage.

### Start the application

```bash
./start.sh
```

The script starts:

```text
Spring Boot -> http://localhost:8080
React/Vite  -> http://localhost:5173
```

Open:

```text
http://localhost:5173
```

Health check:

```text
http://localhost:8080/api/health
```

Stop with:

```text
Ctrl+C
```

### Windows

Run `start.sh` and `build.sh` from Git Bash or another Bash-compatible shell.

---

## 9. Test cases

The backend contains automated Spring Boot/JUnit tests covering the main ATM rules.

### Customer and authentication

1. Registration generates a 6-digit Customer ID and login works with PIN.
2. Duplicate customer names are rejected.
3. Invalid PIN is rejected.
4. Invalid PIN format is rejected.
5. Legacy `login(name)` creates a customer for the original assignment flow.
6. Repeated legacy login does not create a duplicate.

### Money operations

7. Deposit increases balance and records a transaction.
8. Withdrawal reduces balance.
9. Withdrawal greater than available balance is rejected.
10. Transfer with sufficient balance moves money.
11. Transfer greater than available balance creates an IOU.
12. Deposit automatically settles outstanding debt.
13. Transfer settles an opposite debt before creating a new debt.
14. Transfer to the same customer is rejected.
15. Invalid amounts are rejected.
16. Transaction history is recorded.

### Manual UI checks

After automated tests pass:

1. Register Alice.
2. Register Bob.
3. Login as Alice.
4. Deposit money.
5. Withdraw money.
6. Transfer to Bob.
7. Try withdrawing more than the balance and verify the button is disabled.
8. Try clicking Deposit/Withdraw/Transfer repeatedly and verify only one request is submitted.
9. Open Transaction History and verify newest records appear first.
10. Click **Export CSV** and verify the CSV contains the displayed records.
11. Stop the application.
12. Run `start.sh` again and verify the H2 database starts clean with no previous customers.

---

## 10. Design decisions

### Money

`BigDecimal` is used instead of floating-point arithmetic for monetary values.

### Database

H2 is intentionally in-memory. This provides real JPA/Hibernate persistence while the application is running but guarantees no state carries over to the next invocation.

### Authentication

PINs are BCrypt-hashed. Session tokens are held in memory because persistent authentication is not required for this assignment.

### Customer ID

The banking-facing identifier is a generated 6-digit Customer ID rather than the database primary key.

### Debt / IOU

When a transfer cannot be fully funded:

1. Any applicable opposite debt is settled first.
2. Available sender balance is transferred.
3. Remaining shortfall becomes an IOU.
4. Future deposits settle the debtor's outstanding IOUs first.

### UI concurrency

Deposit, withdrawal, transfer and other actions are disabled while a request is in progress to prevent accidental duplicate submissions.

### Transaction history

Transactions are persisted in H2 and retrieved in descending creation-time order. The UI renders them as a grid and supports CSV export.

---

## 11. Submission checklist

Before creating the final Git archive:

```text
[ ] ./build.sh succeeds
[ ] ./start.sh starts backend and frontend
[ ] Register customer
[ ] Login with Customer ID + PIN
[ ] Verify browser does not show HTTP Basic username/password popup
[ ] Deposit
[ ] Withdraw
[ ] Transfer
[ ] Insufficient withdrawal validation
[ ] IOU creation
[ ] IOU settlement
[ ] Transaction history
[ ] Transaction history newest-first
[ ] CSV export
[ ] Logout
[ ] Restart produces clean H2 state
[ ] No binaries/executables included in Git archive
[ ] README included
[ ] TECHNICAL_DOCUMENTATION.md included
```
