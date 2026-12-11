extern bool isFDS;
void FDSSoundReset(void);

void FCEU_FDSInsert(void);
//void FCEU_FDSEject(void);
void FCEU_FDSSelect(void);

// Host controls use zero-based sides and change selection only while ejected.
int FCEU_FDSGetSideCount(void);
int FCEU_FDSGetSide(void);
bool FCEU_FDSIsInserted(void);
bool FCEU_FDSSetInserted(bool inserted);
bool FCEU_FDSSetSide(int side);
